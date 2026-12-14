package io.signaltrail;

import android.content.Intent;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.makeMeasureSpec;
import static io.signaltrail.FlowTest.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk={29,35},qualifiers="w400dp-h820dp-mdpi")
public class MapViewportTest {
    @Before @After public void resetRecorder() {
        Recorder.active = 0;
        Recorder.lastTrip = 0;
        Recorder.status = "";
        Recorder.lastFix = 0;
    }

    private static ScrollView page(MainActivity activity) {
        return activity.pages[MainActivity.MAP];
    }

    private static LinearLayout root(MainActivity activity) {
        return (LinearLayout) page(activity).getParent();
    }

    private static void layout(MainActivity activity, int widthDp, int heightDp) {
        LinearLayout root = root(activity);
        int width = activity.dp(widthDp);
        int height = activity.dp(heightDp);
        root.measure(makeMeasureSpec(width, EXACTLY), makeMeasureSpec(height, EXACTLY));
        root.layout(0, 0, width, height);
    }

    private static int mapFloor(MainActivity activity) {
        return activity.dp(page(activity).getHeight() < activity.dp(520) ? 140 : 160);
    }

    private static Rect boundsIn(ScrollView page, View view) {
        Rect bounds = new Rect(0, 0, view.getWidth(), view.getHeight());
        page.offsetDescendantRectToMyCoords(view, bounds);
        return bounds;
    }

    private static void assertVisibleIn(ScrollView page, View view) {
        Rect bounds = boundsIn(page, view);
        assertTrue(view.isShown());
        assertTrue(bounds.width() > 0 && bounds.height() > 0);
        assertTrue("Outside viewport: " + bounds, bounds.left >= 0 && bounds.top >= 0
                && bounds.right <= page.getWidth() && bounds.bottom <= page.getHeight());
    }

    @Test public void recording5gShowsParameterControlsAndHintAtScrollOrigin() throws Exception {
        assertRecordingPortrait(2, "5G");
    }

    @Test public void recordingLatencyShowsControlsAndTwoLineHintAtScrollOrigin() throws Exception {
        assertRecordingPortrait(4, "Latency");
    }

    private void assertRecordingPortrait(int layer, String label) throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            idle(activity);
            if (layer == 2) {
                // A GPS reading without 5G measurements displays the no-data hint.
                Sample point = new Sample();
                point.lat = 57.78;
                point.lon = 12.92;
                activity.points.add(point);
            }
            assertTrue(activity.tabs[layer].performClick());
            Recorder.active = activity.trip.id;
            Recorder.lastTrip = activity.trip.id;
            Recorder.status = "Waiting for GPS";
            activity.refresh();
            if (layer == 4) {
                String guidance = activity.hint.getText().toString();
                assertEquals("Enable latency in Tools before recording.", guidance);
                // At this viewport width the default wording fits the message on one line at 400 dp.
                activity.hint.setText(guidance.replace(" before", "\nbefore"));
            }
            LinearLayout root = root(activity);
            if (Build.VERSION.SDK_INT >= 35) {
                root.dispatchApplyWindowInsets(new WindowInsets.Builder()
                        .setInsets(WindowInsets.Type.systemBars(),
                                Insets.of(0, activity.dp(36), 0, activity.dp(48)))
                        .build());
            }
            layout(activity, 400, 820);
            if (Build.VERSION.SDK_INT >= 35) {
                assertEquals(activity.dp(36), root.getChildAt(0).getHeight());
                assertEquals(activity.dp(48), root.getPaddingBottom());
            }
            ScrollView page = page(activity);
            LinearLayout tools = (LinearLayout) activity.baseButton.getParent();
            System.out.printf("SDK %d recording %s: viewport=%d map=%d floor=%d tools=%s hint=%s lines=%d pageBottom=%d dockTop=%d%n",
                    Build.VERSION.SDK_INT, label, page.getHeight(), activity.map.getHeight(), mapFloor(activity),
                    boundsIn(page, tools), boundsIn(page, activity.hint), activity.hint.getLineCount(),
                    page.getBottom(), activity.dock.getTop());
            assertEquals(0, page.getScrollY());
            assertTrue(activity.map.getHeight() >= mapFloor(activity));
            assertTrue(page.getBottom() <= activity.dock.getTop());
            assertVisibleIn(page, activity.sub);
            assertTrue(activity.dock.isShown());
            assertTrue(activity.status.isShown());
            assertTrue(activity.status.getText().toString().startsWith("Waiting for GPS"));
            assertTrue(activity.main.isShown());
            assertEquals("Pause recording", activity.main.getText().toString());
            View parameter = (View) activity.metric.getParent();
            if (layer == 2) {
                assertVisibleIn(page, parameter);
            } else {
                assertEquals(View.GONE, parameter.getVisibility());
                assertEquals(2, activity.hint.getLineCount());
            }
            Rect toolsBounds = boundsIn(page, tools);
            Rect hintBounds = boundsIn(page, activity.hint);
            assertTrue("Tools " + toolsBounds + " and hint " + hintBounds
                    + " must fit the " + page.getHeight() + " px viewport",
                    toolsBounds.bottom <= page.getHeight() && hintBounds.bottom <= page.getHeight());
            assertVisibleIn(page, tools);
            for (String description : new String[]{"Zoom out", "Zoom in", "Fit to survey"}) {
                View control = null;
                for (int i = 0; i < tools.getChildCount() && control == null; i++) {
                    View child = tools.getChildAt(i);
                    if (description.equals(child.getContentDescription())) control = child;
                }
                assertNotNull(description, control);
                assertVisibleIn(page, control);
            }
            assertEquals("Heat", activity.heatButton.getText().toString());
            assertEquals("Streets", activity.baseButton.getText().toString());
            assertVisibleIn(page, activity.heatButton);
            assertVisibleIn(page, activity.baseButton);
            assertSame(tools, activity.expand.getParent());
            assertEquals("Expand map", activity.expand.getContentDescription());
            assertVisibleIn(page, activity.expand);
            assertVisibleIn(page, activity.hint);

            View readout = (View) activity.network.getParent();
            assertEquals("Live signal details", readout.getContentDescription());
            assertVisibleIn(page, readout);
            assertTrue(readout.getHeight() >= activity.dp(34));
            assertTrue(readout.performClick());
            assertEquals(MainActivity.SIGNALS, activity.page);
        }
    }

    @Test public void constrainedViewportKeepsMapFloorAndCanScrollToControls() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            idle(activity);
            activity.tabs[4].performClick();
            layout(activity, 400, 370);
            ScrollView page = page(activity);
            int contentHeight = page.getChildAt(0).getHeight();
            System.out.printf("SDK %d constrained: viewport=%d content=%d map=%d floor=%d tools=%s hint=%s%n",
                    Build.VERSION.SDK_INT, page.getHeight(), contentHeight, activity.map.getHeight(),
                    mapFloor(activity), boundsIn(page, (View) activity.baseButton.getParent()),
                    boundsIn(page, activity.hint));
            assertTrue(contentHeight - activity.map.getHeight() + mapFloor(activity) > page.getHeight());
            assertTrue(activity.map.getHeight() >= mapFloor(activity));
            assertTrue(page.canScrollVertically(1));
            page.scrollTo(0, contentHeight);
            assertTrue(page.getScrollY() > 0);
            assertTrue(activity.hint.getBottom() - page.getScrollY() <= page.getHeight());
            assertTrue(activity.hint.getTop() >= page.getScrollY());
        }
    }

    @Test public void expandRestoresHeaderAndDividerStaysAboveDockAcrossTabs() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            idle(activity);
            layout(activity, 400, 820);
            int normalHeight = activity.map.getHeight();
            activity.expandMap(true);
            layout(activity, 400, 820);
            assertEquals(View.GONE, activity.hero.getVisibility());
            assertEquals(View.GONE, activity.survey.getVisibility());
            assertTrue(activity.map.getHeight() > normalHeight);
            activity.expandMap(false);
            layout(activity, 400, 820);
            assertTrue(activity.hero.isShown());
            assertTrue(activity.survey.isShown());
            assertEquals(normalHeight, activity.map.getHeight());

            LinearLayout root = root(activity);
            View divider = root.getChildAt(root.indexOfChild(activity.dock) - 1);
            assertEquals(View.class, divider.getClass());
            for (TextView tab : activity.nav) {
                assertTrue(tab.performClick());
                layout(activity, 400, 820);
                assertSame(divider, root.getChildAt(root.indexOfChild(activity.dock) - 1));
                assertTrue(divider.isShown());
                assertTrue(divider.getHeight() > 0);
            }
        }
    }

    @Test public void planAndOutdoorBrowseExposeTheExpectedActions() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            idle(activity);
            long outdoor = activity.trip.id;
            activity.open(activity.store.create("Indoor viewport test", true));
            idle(activity);
            layout(activity, 400, 820);
            assertTrue(activity.trip.indoor);
            assertEquals("Plan", activity.baseButton.getText().toString());
            assertTrue(activity.baseButton.performClick());
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, shadowOf(activity).getNextStartedActivityForResult().intent.getAction());
            assertEquals(View.GONE, activity.locateButton.getVisibility());

            activity.open(outdoor);
            idle(activity);
            assertFalse(activity.trip.indoor);
            assertEquals("Streets", activity.baseButton.getText().toString());
            assertTrue(activity.baseButton.performClick());
            assertTrue(last().getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick());
            idle(activity);
            layout(activity, 400, 820);
            assertTrue(activity.streets);
            assertTrue(activity.locateButton.isShown());
            assertEquals("Locate me", activity.locateButton.getText().toString());
            assertTrue(activity.locateButton.performClick());
            assertEquals(MainActivity.LOCATE, shadowOf(activity).getLastRequestedPermission().requestCode);
            assertTrue(activity.baseButton.performClick());
            layout(activity, 400, 820);
            assertFalse(activity.streets);
            assertEquals(View.GONE, activity.locateButton.getVisibility());
        }
    }
}
