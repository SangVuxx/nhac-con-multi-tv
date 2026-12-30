package vn.nhaccon.fixture;
import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;
public class FixtureActivity extends Activity {
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        TextView view=new TextView(this);
        view.setText("Test-only foreground game");
        view.setGravity(Gravity.CENTER);
        setContentView(view);
    }
}
