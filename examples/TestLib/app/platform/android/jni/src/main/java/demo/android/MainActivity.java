package demo.android;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import demo.game.TestLibApp;

public final class MainActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String run = getIntent().getStringExtra("run");
        boolean success = false;
        try {
            success = TestLibApp.run();
        } catch (Throwable error) {
            Log.e("JParserChecks", "TestLib JNI failed", error);
        }
        String result = "TestLib jni " + (success ? "pass" : "fail");
        Log.i("JParserChecks", run + " " + result);
        var text = new TextView(this);
        text.setText(result);
        setContentView(text);
    }
}
