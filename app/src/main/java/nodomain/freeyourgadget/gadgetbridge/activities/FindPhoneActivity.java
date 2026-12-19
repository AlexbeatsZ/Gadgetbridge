/*  Copyright (C) 2018-2024 Andreas Shimokawa, Anemograph, Carsten Pfeiffer,
    Cre3per, Daniele Gobbetti, Dmitriy Bogdanov, José Rebelo, Pauli Salmenrinne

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
package nodomain.freeyourgadget.gadgetbridge.activities;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.widget.Button;

import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.util.GB;
import nodomain.freeyourgadget.gadgetbridge.util.GBPrefs;


public class FindPhoneActivity extends AbstractGBActivity {
    private static final Logger LOG = LoggerFactory.getLogger(FindPhoneActivity.class);

    public static final String ACTION_FOUND = "nodomain.freeyourgadget.gadgetbridge.findphone.action.reply";
    public static final String ACTION_VIBRATE = "nodomain.freeyourgadget.gadgetbridge.findphone.action.vibrate";
    public static final String ACTION_RING = "nodomain.freeyourgadget.gadgetbridge.findphone.action.ring";

    public static final String EXTRA_RING = "extra_ring";

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action != null) {
                LOG.info("Got action: {}", action);

                switch (action) {
                    case ACTION_FOUND:
                        finish();
                        break;
                    case ACTION_VIBRATE:
                        stopSound();
                        break;
                    case ACTION_RING:
                        playRingtone();
                        break;
                }
            }
        }
    };

    Vibrator mVibrator;
    AudioManager mAudioManager;
    private int userVolume = -1;
    MediaPlayer mp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        setContentView(R.layout.activity_find_phone);

        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_FOUND);
        filter.addAction(ACTION_VIBRATE);
        filter.addAction(ACTION_RING);
        LocalBroadcastManager.getInstance(this).registerReceiver(mReceiver, filter);
        ContextCompat.registerReceiver(this, mReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED); // for ACTION_FOUND

        Button foundButton = findViewById(R.id.foundbutton);
        foundButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        final boolean ring = intent.getBooleanExtra(EXTRA_RING, true);

        GB.removeNotification(GB.NOTIFICATION_ID_PHONE_FIND, this);

        vibrate();
        if (ring) {
            playRingtone();
        } else {
            stopSound();
        }
        GBApplication.deviceService().onFindPhone(true);
    }

    private void vibrate() {
        mVibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        long[] vibrationPattern = new long[]{1000, 1000};

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            VibrationEffect vibrationEffect = VibrationEffect.createWaveform(vibrationPattern, 0);

            mVibrator.vibrate(vibrationEffect);
        } else {
            mVibrator.vibrate(vibrationPattern, 0);
        }
    }

    private void playRingtone() {
        if (mp != null) {
            return; // A second START must not replace the original volume with the maximum.
        }
        mAudioManager = getSystemService(AudioManager.class);
        mp = new MediaPlayer();
        try {
            final Uri configured = Uri.parse(GBApplication.getPrefs().getString(GBPrefs.PING_TONE,
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE).toString()));
            final Uri resolved = "media".equals(configured.getAuthority()) && configured.getBooleanQueryParameter("canonical", false)
                    ? getContentResolver().uncanonicalize(configured) : null;
            mp.setDataSource(this, resolved != null ? resolved : configured);
            startAlarm();
        } catch (final Exception e) {
            LOG.warn("Configured ringtone unavailable, using bundled tone: {}", e.getClass().getSimpleName());
            try (AssetFileDescriptor afd = getResources().openRawResourceFd(R.raw.ping_tone)) {
                mp.reset();
                mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                startAlarm();
            } catch (final Exception fallbackError) {
                LOG.warn("Failed to play fallback ringtone", fallbackError);
                stopSound();
            }
        }
    }

    private void startAlarm() throws java.io.IOException {
        mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build());
        mp.setLooping(true);
        mp.prepare();
        mp.setOnErrorListener((player, what, extra) -> {
            if (mp == player) {
                stopSound();
            }
            return true;
        });
        if (mAudioManager != null && userVolume < 0) {
            try {
                userVolume = mAudioManager.getStreamVolume(AudioManager.STREAM_ALARM);
                final int max = mAudioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                mAudioManager.setStreamVolume(AudioManager.STREAM_ALARM, max, 0);
                LOG.info("Find phone alarm volume {} -> {} (max {})", userVolume,
                        mAudioManager.getStreamVolume(AudioManager.STREAM_ALARM), max);
            } catch (final SecurityException e) {
                LOG.warn("System policy prevented raising the alarm volume", e);
            }
        }
        mp.start();
    }

    private void stopSound() {
        if (mp != null) {
            mp.release();
            mp = null;
        }
        if (mAudioManager != null && userVolume >= 0) {
            try {
                mAudioManager.setStreamVolume(AudioManager.STREAM_ALARM, userVolume, 0);
                LOG.info("Restored alarm volume to {}", mAudioManager.getStreamVolume(AudioManager.STREAM_ALARM));
            } catch (final SecurityException e) {
                LOG.warn("System policy prevented restoring the alarm volume", e);
            } finally {
                userVolume = -1;
            }
        }
    }

    @Override
    public void finish() {
        stopSound();
        if (mVibrator != null) {
            mVibrator.cancel();
        }
        super.finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (mVibrator != null) {
            mVibrator.cancel();
        }
        stopSound();
        GBApplication.deviceService().onFindPhone(false);

        LocalBroadcastManager.getInstance(this).unregisterReceiver(mReceiver);
        unregisterReceiver(mReceiver);
    }
}
