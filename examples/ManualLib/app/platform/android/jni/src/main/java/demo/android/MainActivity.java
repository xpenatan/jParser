package demo.android;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import demo.game.ManualLibApp;

public final class MainActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String run = getIntent().getStringExtra("run");
        boolean success = false;
        try {
            success = ManualLibApp.run();
        } catch (Throwable error) {
            Log.e("JParserChecks", "ManualLib JNI failed", error);
        }
        String result = "ManualLib jni " + (success ? "pass" : "fail");
        Log.i("JParserChecks", run + " " + result);
        var text = new TextView(this);
        text.setText(result);
        setContentView(text);
    }
}
