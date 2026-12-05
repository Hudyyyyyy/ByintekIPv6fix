package com.hudy.wififix;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView tv;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        tv = new TextView(this);
        tv.setTextSize(22);
        tv.setTextColor(Color.WHITE);
        tv.setBackgroundColor(Color.rgb(20, 24, 40));
        tv.setPadding(60, 50, 60, 50);
        tv.setGravity(Gravity.TOP);
        tv.setText("WiFi Fix (IPv6 off)\n\n");
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.rgb(20, 24, 40));
        sv.addView(tv);
        setContentView(sv);

        new Thread(() -> {
            final AdbClient.Log log = s -> runOnUiThread(() -> tv.append(s + "\n"));
            Fixer.run(getFilesDir(), log, 12, 90000);
            runOnUiThread(() -> tv.append("\nPress BACK to close. The fix runs automatically after every restart (Settings > Accessibility > WiFi Fix auto-start)."));
        }).start();
    }
}
