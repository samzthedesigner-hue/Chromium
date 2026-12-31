package com.chromium.agent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
        public class ChromiumLaunchTest {
    @Test public void mainActivityLaunchesAndBuildsItsContentView() {
        try(ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                assertNotNull(activity.findViewById(android.R.id.content));
                assertEquals("com.chromium.agent", activity.getPackageName());
            });
        }
    }
}
