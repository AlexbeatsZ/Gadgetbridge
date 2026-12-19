/*  Copyright (C) 2026 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.DeviceType;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.Aivs;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.AivsInstruction;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.AivsInstructionList;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.AivsLlmLoadingCard;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.AivsLlmToastStream;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.AivsRecognizeResult;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.AivsRecognizeResultItems;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.AivsText;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.XiaomiProto;
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.services.XiaomiVoiceHandler;
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.voicemic.AssistantPanelSession;
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.voicemic.VoiceMicContract;
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.voicemic.VoiceMicHub;

/**
 * Hands the band's voice assistant over to the phone's default assistant.
 * <p>
 * The band cannot be used as a Bluetooth headset microphone (its HFP uplink is silent outside real calls, see
 * docs/design/xiaomi-s4-official-audio.md). Instead the band keeps streaming its own voice channel, which is
 * decoded here and fed to the assistant through {@link VoiceMicHub}; Gadgetbridge's Xposed hook in the Google app
 * replaces what the assistant's recording reads with that audio. The band's assistant screen stays open while the
 * phone assistant listens. Once it stops recording the band stops capturing and shows a loading card; the answer
 * text the assistant then shows on the phone is sent to the band as an LLM answer card, the way the official app
 * shows answers of its own large model.
 */
public class XiaomiVoiceAssistantBridge implements XiaomiVoiceHandler.Listener, VoiceMicHub.Listener,
        VoiceMicHub.AnswerListener {
    private static final Logger LOG = LoggerFactory.getLogger(XiaomiVoiceAssistantBridge.class);

    public static final String PREF_VOICE_ASSISTANT_HANDOFF = "xiaomi_voice_assistant_handoff";

    public static final String PREF_VOICE_ASSISTANT_PLAYBACK = "xiaomi_voice_assistant_playback";

    public static final int COMMAND_TYPE_AIVS = 14;
    public static final int CMD_AIVS_INSTRUCTIONS = 0;
    public static final int RESULT_RECOGNIZE_RESULT = 2;
    public static final int RESULT_STOP_CAPTURE = 3;
    public static final int RESULT_DIALOG_FINISH = 4;
    public static final int RESULT_TEMPLATE_TOAST = 256;
    public static final int RESULT_LLM_LOADING_CARD = 289;
    public static final int RESULT_LLM_TOAST_STREAM = 292;
    public static final int RESULT_LLM_FINISH_STREAM = 293;

    // the assistant may stop a probe recording and open the real one right after
    private static final long STOPPED_GRACE_MS = 1500;
    static final long LISTEN_START_TIMEOUT_MS = 10000;
    // finish the band's dialog in any case after this long
    private static final long MAX_DIALOG_MS = 60000;
    // how long the band waits for the assistant's answer
    private static final int ANSWER_TIMEOUT_S = 30;
    // the answer text is updated while it streams in; it is sent once it stopped changing
    private static final long ANSWER_SETTLE_MS = 1500;
    // the official app cuts texts for the band at this length
    private static final int MAX_ANSWER_CHARS = 1000;
    // delay after SCO closes before clearing the active HFP call device
    static final long DEACTIVATE_SETTLE_MS = 300;
    // clear any stale watch active-HFP state shortly after connecting
    static final long ATTACH_CLEANUP_MS = 2000;

    interface HeadsetActivator {
        void ensureActive(Context context, String address, String reason, @Nullable Runnable then);

        void requestVoiceKey(Context context, BooleanSupplier stillNeeded, Runnable failed);

        void ensureInactive(Context context, String address, String reason, @Nullable BooleanSupplier shouldProceed);
    }

    private static final HeadsetActivator DEFAULT_HEADSET_ACTIVATOR = new HeadsetActivator() {
        @Override
        public void ensureActive(final Context context, final String address, final String reason,
                                 @Nullable final Runnable then) {
            XiaomiHeadsetActivator.ensureActive(context, address, reason, then);
        }

        @Override
        public void requestVoiceKey(final Context context, final BooleanSupplier stillNeeded, final Runnable failed) {
            XiaomiHeadsetActivator.requestVoiceKey(context, stillNeeded, failed);
        }

        @Override
        public void ensureInactive(final Context context, final String address, final String reason,
                                   @Nullable final BooleanSupplier shouldProceed) {
            XiaomiHeadsetActivator.ensureInactive(context, address, reason, shouldProceed);
        }
    };

    private final XiaomiSupport support;
    private final HeadsetActivator headsetActivator;
    private final VoiceMicHub hub = VoiceMicHub.getInstance();
    private final AssistantPanelSession panelSession = AssistantPanelSession.getInstance();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable listenTimeout = () -> failVoiceStart(this.panelToken);
    private final Runnable finishTimeout = this::onAnswerTimeout;
    private final Runnable finishAfterStop = () -> awaitAnswer(true);
    private final XiaomiAssistantPlayback playback = new XiaomiAssistantPlayback();
    private final Runnable sendAnswer = this::sendAnswer;
    private final Runnable deactivateWatchCallDevice = this::deactivateWatchCallDeviceIfIdle;
    @Nullable
    private Context receiverContext;
    private String deactivateReason = "idle";

    // session handed over and not finished yet
    private volatile int activeSession = -1;
    private volatile long panelToken;
    // the band shows a loading card and waits for the assistant's answer
    private volatile boolean awaitingAnswer;
    private volatile boolean listeningStarted;
    @Nullable
    private String answer;
    // what was said, as transcribed in the assistant's panel
    @Nullable
    private String query;
    // panel texts seen outside a session, such as the input hint, are not transcripts
    private final Set<String> idleTexts = new HashSet<>();

    public XiaomiVoiceAssistantBridge(final XiaomiSupport support) {
        this(support, DEFAULT_HEADSET_ACTIVATOR);
    }

    @VisibleForTesting
    XiaomiVoiceAssistantBridge(final XiaomiSupport support, final HeadsetActivator headsetActivator) {
        this.support = support;
        this.headsetActivator = headsetActivator;
        hub.setAnswerListener(this);
        playback.setOnRouteClosed(() -> handler.post(() -> scheduleDeactivateIfIdle("playback finished", DEACTIVATE_SETTLE_MS)));
    }

    private boolean playbackEnabled() {
        final GBDevice device = support.getDevice();
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && device != null && device.getType() == DeviceType.XIAOMI_WATCH_S4
                && GBApplication.getDeviceSpecificSharedPrefs(device.getAddress())
                .getBoolean(PREF_VOICE_ASSISTANT_PLAYBACK, false);
    }

    private boolean isEnabled() {
        final GBDevice device = support.getDevice();
        return device != null && GBApplication.getDeviceSpecificSharedPrefs(device.getAddress())
                .getBoolean(PREF_VOICE_ASSISTANT_HANDOFF, false);
    }

    @Override
    public void onVoiceStart(final int sessionId) {
        if (!isEnabled()) {
            return;
        }
        if (activeSession >= 0) {
            // the band restarted its session while the assistant still listens; keep feeding
            LOG.debug("Voice session {} while session {} is handed over", sessionId, activeSession);
            return;
        }
        listeningStarted = false;
        activeSession = Math.max(sessionId, 0);
        awaitingAnswer = false;
        handler.removeCallbacks(deactivateWatchCallDevice);
        playback.stop();
        if (playbackEnabled()) {
            // the answer should start on the watch, not on the phone speaker while the watch's route opens
            playback.hold(support.getContext());
        }
        answer = null;
        query = null;
        LOG.info("Handing voice session {} over to the phone assistant", sessionId);
        hub.startSession(this);
        handler.removeCallbacks(finishTimeout);
        handler.postDelayed(finishTimeout, MAX_DIALOG_MS);
        final long launchedPanel = panelSession.begin();
        panelToken = launchedPanel;
        final Context context = support.getContext();
        final GBDevice device = support.getDevice();
        final Runnable launch = () -> {
            if (panelToken != launchedPanel || activeSession < 0) {
                // cancelled on the band meanwhile
                return;
            }
            if (device != null && device.getType() == DeviceType.XIAOMI_WATCH_S4) {
                headsetActivator.requestVoiceKey(context, () -> waitingForVoiceStart(launchedPanel),
                        () -> failVoiceStart(launchedPanel));
            } else if (!launchAssistant(context)) {
                panelSession.detach(launchedPanel);
                clearDialog();
            }
        };
        if (device == null) {
            launch.run();
            return;
        }
        if (device.getType() == DeviceType.XIAOMI_WATCH_S4) {
            handler.postDelayed(listenTimeout, LISTEN_START_TIMEOUT_MS);
        }
        // the assistant refuses the headset voice command unless a call device is active;
        // activate the watch only for this session and clear it once the session/playback finishes
        headsetActivator.ensureActive(context, device.getAddress(), "voice start", launch);
    }

    private boolean waitingForVoiceStart(final long token) {
        return panelToken == token && activeSession >= 0 && !awaitingAnswer && !listeningStarted;
    }

    private void failVoiceStart(final long token) {
        if (!waitingForVoiceStart(token)) {
            return;
        }
        LOG.warn("Phone assistant did not start listening for watch session {}", activeSession);
        panelSession.detach(token);
        awaitAnswer(false);
        answer = support.getContext().getString(R.string.xiaomi_voice_assistant_not_listening);
        sendAnswer();
    }

    /**
     * Registers the watch's silent-HFP address for the assistant hook and clears any stale active-HFP state
     * left over from an earlier session so the phone's own microphone stays unaffected while idle.
     */
    public void attach(final Context context) {
        if (context == null) {
            return;
        }
        receiverContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        final GBDevice device = support.getDevice();
        if (device != null && device.getType() == DeviceType.XIAOMI_WATCH_S4) {
            hub.setMutedHfpAddress(device.getAddress());
        }
        scheduleDeactivateIfIdle("attach cleanup", ATTACH_CLEANUP_MS);
    }

    private boolean needsWatchCallDevice() {
        return (activeSession >= 0 && !awaitingAnswer) || playback.isActive();
    }

    private void scheduleDeactivateIfIdle(final String reason, final long delayMs) {
        if (needsWatchCallDevice()) {
            return;
        }
        deactivateReason = reason;
        handler.removeCallbacks(deactivateWatchCallDevice);
        handler.postDelayed(deactivateWatchCallDevice, delayMs);
    }

    private void deactivateWatchCallDeviceIfIdle() {
        if (needsWatchCallDevice()) {
            return;
        }
        final GBDevice device = support.getDevice();
        final Context context = receiverContext != null ? receiverContext : support.getContext();
        if (device == null || context == null) {
            return;
        }
        headsetActivator.ensureInactive(context, device.getAddress(), deactivateReason, () -> !needsWatchCallDevice());
    }

    @Override
    public void onVoicePcm(final int sessionId, final short[] pcm, final int samples) {
        hub.onPcm(pcm, samples);
    }

    @Override
    public void onVoiceEnd(final int sessionId, final boolean quit) {
        LOG.debug("Band voice session {} {}", sessionId, quit ? "quit" : "ended");
        // AUDIO_END is only the end of capture; QUIT explicitly abandons the dialog.
        if (quit) {
            final long cancelledPanel = panelToken;
            handler.post(() -> cancelDialog(sessionId, cancelledPanel));
        }
    }

    private void cancelDialog(final int sessionId, final long cancelledPanel) {
        if (cancelledPanel != panelToken || (activeSession >= 0 && sessionId >= 0 && sessionId != activeSession)) {
            return;
        }
        final boolean closePanel = panelSession.cancel(cancelledPanel);
        final boolean stoppedPlayback = playback.stop();
        if (activeSession < 0 && !closePanel && !stoppedPlayback) {
            return;
        }
        LOG.info("Voice session cancelled on the band");
        clearDialog();
        if (closePanel) {
            support.getContext().sendBroadcast(new Intent(VoiceMicContract.ACTION_CANCEL)
                    .setPackage(VoiceMicContract.ASSISTANT_PACKAGE)
                    .putExtra(VoiceMicContract.KEY_PANEL_TOKEN, cancelledPanel));
        }
    }

    @Override
    public void onAssistantSpeaking() {
        handler.post(() -> {
            if (activeSession >= 0 && !awaitingAnswer) {
                // speaking means listening is over; no need to wait for a probe recording to reopen
                handler.removeCallbacks(finishAfterStop);
                awaitAnswer(true);
            }
        });
    }

    @Override
    public void onAssistantStartedListening() {
        listeningStarted = true;
        handler.removeCallbacks(listenTimeout);
        handler.post(() -> handler.removeCallbacks(finishAfterStop));
    }

    @Override
    public void onAssistantStoppedListening() {
        handler.post(() -> {
            handler.removeCallbacks(finishAfterStop);
            handler.postDelayed(finishAfterStop, STOPPED_GRACE_MS);
        });
    }

    /** The assistant stopped listening: stop the band's capture and show a loading card until the answer comes. */
    private void awaitAnswer(final boolean recordingStopped) {
        if (activeSession < 0 || awaitingAnswer) {
            return;
        }
        handler.removeCallbacks(listenTimeout);
        hub.endSession();
        awaitingAnswer = true;
        LOG.info("Voice session {}: assistant stopped listening, waiting for its answer", activeSession);
        // the band only shows results after a final recognition result; without one it asks to say it again
        support.sendCommand("aivs recognized", buildRecognizeResultCommand(activeSession, query != null ? query : "Gemini", true));
        support.sendCommand("aivs stop capture", buildStopCaptureCommand(activeSession, null));
        support.sendCommand("aivs loading", buildLoadingCardCommand(activeSession, ANSWER_TIMEOUT_S));
        final GBDevice device = support.getDevice();
        if (recordingStopped && device != null && playbackEnabled()) {
            playback.arm(support.getContext(), device.getAddress());
        } else {
            playback.release();
            scheduleDeactivateIfIdle("capture finished", DEACTIVATE_SETTLE_MS);
        }
        if (answer != null) {
            // already shown while the recording was still open
            handler.removeCallbacks(sendAnswer);
            handler.postDelayed(sendAnswer, ANSWER_SETTLE_MS);
        }
        handler.removeCallbacks(finishTimeout);
        handler.postDelayed(finishTimeout, ANSWER_TIMEOUT_S * 1000L);
    }

    @Override
    public void onAssistantAnswer(final String text) {
        handler.post(() -> {
            if (activeSession < 0) {
                return;
            }
            final String trimmed = text.trim();
            if (trimmed.equals(answer)) {
                return;
            }
            answer = trimmed.isEmpty() ? null : trimmed;
            handler.removeCallbacks(sendAnswer);
            if (awaitingAnswer && answer != null) {
                handler.postDelayed(sendAnswer, ANSWER_SETTLE_MS);
            }
        });
    }

    private void onAnswerTimeout() {
        if (activeSession < 0) {
            return;
        }
        if (!awaitingAnswer) {
            awaitAnswer(false);
        }
        if (answer == null) {
            answer = support.getContext().getString(R.string.xiaomi_voice_assistant_no_visible_response);
        }
        sendAnswer();
    }

    @Override
    public void onAssistantPanelText(final String viewId, final String text) {
        handler.post(() -> {
            LOG.debug("Assistant panel text {}: {}", viewId, text);
            if (activeSession < 0) {
                idleTexts.add(text);
                return;
            }
            if (awaitingAnswer || !viewId.contains("query") || idleTexts.contains(text) || text.equals(query)) {
                return;
            }
            query = text;
            support.sendCommand("aivs recognizing", buildRecognizeResultCommand(activeSession, text, false));
        });
    }

    // Gemini can draw list markers with custom spans, leaving only a zero-width space
    // in the exported text. A single newline is a soft break on the S4.
    private static final Pattern ITEM = Pattern.compile(
            "^((?:- +)?\u200B+ *|- +|([0-9]{1,3})[.)、] +)(.+)$");
    private static final Pattern CAPTION = Pattern.compile(
            "^([\\p{L}][\\p{L}\\p{N} ·、（）()\\-]{0,17})(?:： *|: +)(.+)$");

    private static String formatWatchAnswer(final String raw) {
        final StringBuilder result = new StringBuilder();
        int index = 0;
        boolean fenced = false;
        for (final String line : raw.split("\n", -1)) {
            final String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                fenced = !fenced;
            }
            final Matcher item = ITEM.matcher(trimmed);
            if (fenced || !item.matches()) {
                result.append(line).append('\n');
                if (!trimmed.isEmpty()) {
                    index = 0;
                }
                continue;
            }

            if (result.length() > 1 && result.charAt(result.length() - 2) != '\n') {
                result.append('\n');
            }
            final String body = item.group(3);
            index = item.group(2) == null ? index + 1 : Integer.parseInt(item.group(2));
            final Matcher caption = CAPTION.matcher(body);
            if (caption.matches()) {
                result.append('【').append(index).append(". ").append(caption.group(1).trim())
                        .append("】\n\n").append(caption.group(2));
            } else if (item.group(1).contains("\u200B")) {
                result.append("• ").append(body);
            } else {
                result.append(line);
            }
            result.append('\n');
        }
        return result.toString().trim();
    }

    private void sendAnswer() {
        if (activeSession < 0 || answer == null) {
            return;
        }
        final GBDevice device = support.getDevice();
        final String formatted = device != null && device.getType() == DeviceType.XIAOMI_WATCH_S4
                ? formatWatchAnswer(answer) : answer;
        final int end = formatted.offsetByCodePoints(0,
                Math.min(formatted.codePointCount(0, formatted.length()), MAX_ANSWER_CHARS));
        final String text = formatted.substring(0, end);
        LOG.info("Sending the assistant's answer to the band, {} chars", text.length());
        support.sendCommand("aivs answer", buildAnswerCommand(activeSession, text));
        support.sendCommand("aivs answer end", aivsCommand(AivsInstructionList.newBuilder()
                .addInstruction(instruction(RESULT_LLM_FINISH_STREAM, activeSession))));
        finishDialog("answer sent");
    }

    private void finishDialog(final String reason) {
        if (activeSession >= 0) {
            LOG.info("Finishing voice session {} on the band: {}", activeSession, reason);
            support.sendCommand("aivs finish", awaitingAnswer
                    ? buildDialogFinishCommand(activeSession)
                    : buildFinishCommand(activeSession));
        }
        clearDialog();
    }

    private void clearDialog() {
        handler.removeCallbacks(listenTimeout);
        handler.removeCallbacks(finishTimeout);
        handler.removeCallbacks(finishAfterStop);
        handler.removeCallbacks(sendAnswer);
        awaitingAnswer = false;
        answer = null;
        query = null;
        hub.endSession();
        activeSession = -1;
        scheduleDeactivateIfIdle("dialog cleared", DEACTIVATE_SETTLE_MS);
    }

    private static boolean launchAssistant(final Context context) {
        // what Android starts for a headset's voice button; resolves to the default assistant
        final Intent intent = new Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            LOG.info("Started the phone assistant");
            return true;
        } catch (final ActivityNotFoundException | SecurityException e) {
            LOG.error("Could not start the phone assistant", e);
            return false;
        }
    }

    public void dispose() {
        final Context context = receiverContext != null ? receiverContext : support.getContext();
        receiverContext = null;
        panelSession.detach(panelToken);
        activeSession = -1;
        awaitingAnswer = false;
        playback.stop();
        handler.removeCallbacksAndMessages(null);
        hub.endSession();
        hub.setAnswerListener(null);
        hub.setMutedHfpAddress(null);
        final GBDevice device = support.getDevice();
        if (device != null && context != null) {
            headsetActivator.ensureInactive(context, device.getAddress(), "dispose", () -> true);
        }
    }

    private static AivsInstruction.Builder instruction(final int resultType, final int session) {
        return AivsInstruction.newBuilder().setResultType(resultType).setSessionId(session);
    }

    static XiaomiProto.Command buildStopCaptureCommand(final int sessionId, @Nullable final String toast) {
        final AivsInstructionList.Builder list = AivsInstructionList.newBuilder()
                .addInstruction(instruction(RESULT_STOP_CAPTURE, Math.max(sessionId, 0)));
        if (toast != null) {
            list.addInstruction(instruction(RESULT_TEMPLATE_TOAST, Math.max(sessionId, 0))
                    .setTemplateToast(AivsText.newBuilder().setText(toast)));
        }
        return aivsCommand(list);
    }

    static XiaomiProto.Command buildDialogFinishCommand(final int sessionId) {
        return aivsCommand(AivsInstructionList.newBuilder()
                .addInstruction(instruction(RESULT_DIALOG_FINISH, Math.max(sessionId, 0))));
    }

    /** Stops the band's capture and finishes its dialog, as the official app does at the end of a dialog. */
    static XiaomiProto.Command buildFinishCommand(final int sessionId) {
        return aivsCommand(AivsInstructionList.newBuilder()
                .addInstruction(instruction(RESULT_STOP_CAPTURE, Math.max(sessionId, 0)))
                .addInstruction(instruction(RESULT_DIALOG_FINISH, Math.max(sessionId, 0))));
    }

    static XiaomiProto.Command buildRecognizeResultCommand(final int sessionId, final String text, final boolean isFinal) {
        return aivsCommand(AivsInstructionList.newBuilder()
                .addInstruction(instruction(RESULT_RECOGNIZE_RESULT, Math.max(sessionId, 0))
                        .setRecognizeResult(AivsRecognizeResult.newBuilder()
                                .setIsFinal(isFinal)
                                .setResults(AivsRecognizeResultItems.newBuilder()
                                        .addItem(AivsText.newBuilder().setText(text))))));
    }

    static XiaomiProto.Command buildLoadingCardCommand(final int sessionId, final int timeoutSeconds) {
        return aivsCommand(AivsInstructionList.newBuilder()
                .addInstruction(instruction(RESULT_LLM_LOADING_CARD, Math.max(sessionId, 0))
                        .setLlmLoadingCard(AivsLlmLoadingCard.newBuilder().setTimeout(timeoutSeconds))));
    }

    static XiaomiProto.Command buildAnswerCommand(final int sessionId, final String markdown) {
        return aivsCommand(AivsInstructionList.newBuilder()
                .addInstruction(instruction(RESULT_LLM_TOAST_STREAM, Math.max(sessionId, 0))
                        .setLlmToastStream(AivsLlmToastStream.newBuilder().setMarkdownText(markdown))));
    }

    private static XiaomiProto.Command aivsCommand(final AivsInstructionList.Builder list) {
        return XiaomiProto.Command.newBuilder()
                .setType(COMMAND_TYPE_AIVS)
                .setSubtype(CMD_AIVS_INSTRUCTIONS)
                .setAivs(Aivs.newBuilder().setInstructionList(list))
                .build();
    }
}
