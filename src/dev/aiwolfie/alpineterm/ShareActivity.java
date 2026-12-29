package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Route image shares to the existing terminal without clearing chat on launcher taps. */
public final class ShareActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent source = getIntent();
        String action = source.getAction();
        String type = source.getType();
        if ((Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action))
                && type != null && type.startsWith("image/")) {
            Intent target = new Intent(this, MainActivity.class)
                    .setAction(action)
                    .setDataAndType(source.getData(), type)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            target.setClipData(source.getClipData());
            if (Intent.ACTION_SEND.equals(action)) {
                android.net.Uri stream = source.getParcelableExtra(Intent.EXTRA_STREAM);
                if (stream != null) target.putExtra(Intent.EXTRA_STREAM, stream);
            } else {
                target.putParcelableArrayListExtra(Intent.EXTRA_STREAM,
                        source.getParcelableArrayListExtra(Intent.EXTRA_STREAM));
            }
            startActivity(target);
        }
        finish();
    }
}
