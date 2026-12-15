package app.margin;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/** Finishes a Google Tasks or Microsoft To Do sign-in when the browser hands it back. */
public class AuthActivity extends Activity {
    private Ui ui;
    private TextView status;
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        ui.apply(this);
        col = ui.col();
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setFitsSystemWindows(true);
        col.addView(ui.title("Tasks"), Ui.fill());
        status = ui.body("Connecting your tasks…");
        ui.add(col, status, 16);
        setContentView(ui.page(col, 560));
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handle(i);
    }

    private void handle(Intent i) {
        Uri u = i == null ? null : i.getData();
        if (u == null) { finish(); return; }
        new Thread(() -> {
            try {
                JSONObject acct = TaskSync.finish(this, u);
                TaskSync.refresh(this, true, null);
                runOnUiThread(() -> {
                    Toast.makeText(this, TaskSync.name(acct.optString("provider")) + ": " + acct.optString("email") + " added",
                            Toast.LENGTH_LONG).show();
                    backToSettings();
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "Sign-in didn't finish." : e.getMessage();
                runOnUiThread(() -> {
                    status.setText(msg);
                    ui.add(col, ui.solid("Back to Settings", v -> backToSettings()), 20);
                });
            }
        }).start();
    }

    private void backToSettings() {
        startActivity(new Intent(this, SettingsActivity.class).putExtra("section", "tasks")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
    }
}
