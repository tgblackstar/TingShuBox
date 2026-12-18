package com.tingshubox.app;

import android.app.UiAutomation;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ChromeDeviceTest {
    @Test public void originalPageBringsChromeToForeground()throws Exception{
        UiAutomation ui=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        try(ActivityScenario<MainActivity> screen=ActivityScenario.launch(MainActivity.class)){
            screen.onActivity(a->SourceWindow.launch(a,SourceWindow.target(BookSource.LIAN,BookSource.LIAN.home()),null));
            String foreground="";
            for(int i=0;i<40;i++){
                Thread.sleep(350);
                AccessibilityNodeInfo root=ui.getRootInActiveWindow();
                if(root==null)continue;
                foreground=String.valueOf(root.getPackageName());
                if("com.android.chrome".equals(foreground))break;
            }
            assertEquals("com.android.chrome",foreground);
        }
    }
}
