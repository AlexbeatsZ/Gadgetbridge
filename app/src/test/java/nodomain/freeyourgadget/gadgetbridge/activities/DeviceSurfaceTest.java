package nodomain.freeyourgadget.gadgetbridge.activities;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.appcompat.view.ContextThemeWrapper;

import com.google.android.flexbox.FlexboxLayout;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import nodomain.freeyourgadget.gadgetbridge.R;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class DeviceSurfaceTest {
    @Test
    public void devicePagesUseThemeColorsAndAccessibleActions() {
        for (int theme : new int[]{R.style.GadgetbridgeTheme, R.style.GadgetbridgeThemeDark}) {
            final Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), theme);
            final LayoutInflater inflater = LayoutInflater.from(context);
            final FrameLayout parent = new FrameLayout(context);
            final View page = inflater.inflate(R.layout.fragment_devices, parent, false);
            assertEquals(View.GONE, page.findViewById(R.id.devices_empty).getVisibility());
            final View item = inflater.inflate(R.layout.device_itemv2, parent, false);
            final MaterialCardView card = item.findViewById(R.id.card_view);
            assertEquals(MaterialColors.getColor(card, com.google.android.material.R.attr.colorSurfaceContainerLow),
                    card.getCardBackgroundColor().getDefaultColor());
            final FlexboxLayout actions = item.findViewById(R.id.device_info_icons);
            for (int i = 0; i < 10; i++) {
                inflater.inflate(R.layout.device_card_item, actions);
            }
            final float density = context.getResources().getDisplayMetrics().density;
            for (int width : new int[]{360, 256}) {
                final int px = Math.round(width * density);
                actions.measure(View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                actions.layout(0, 0, px, actions.getMeasuredHeight());
                assertEquals(width == 360 ? 2 : 3, actions.getFlexLines().size());
                for (int i = 0; i < 10; i++) {
                    final View button = actions.getChildAt(i);
                    assertTrue(button.getWidth() >= Math.round(48 * density));
                    assertTrue(button.getHeight() >= Math.round(48 * density));
                    assertTrue(button.getLeft() >= 0 && button.getRight() <= px);
                }
            }
            final View find = inflater.inflate(R.layout.activity_find_phone, parent, false);
            assertNotNull(find.findViewById(R.id.foundbutton));
            final ViewGroup heart = (ViewGroup) inflater.inflate(R.layout.heart_rate_dialog, parent, false);
            assertNotNull(heart.findViewById(R.id.heart_rate_dialog_loading_layout));
        }
    }
}
