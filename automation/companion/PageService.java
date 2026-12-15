package local.mocha.pages;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;
import java.io.FileDescriptor;
import java.io.PrintWriter;

public final class PageService extends AccessibilityService {
    private int windowChanges;
    private int received;
    private int rejected;
    private int accepted;
    private String lastMode = "WAIT";

    @Override protected void onServiceConnected() {
        publish("WAIT");
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            windowChanges++;
            return;
        }
        if (type != AccessibilityEvent.TYPE_VIEW_SCROLLED
                && type != AccessibilityEvent.TYPE_VIEW_SELECTED) return;
        received++;
        String mode = PageMode.classify(event.getPackageName(), event.getScrollX(),
                event.getMaxScrollX(), event.getScrollY(), event.getMaxScrollY());
        if (mode == null) {
            rejected++;
            return;
        }
        accepted++;
        if (!mode.equals(lastMode)) publish(mode);
    }

    @Override protected void dump(FileDescriptor fd, PrintWriter out, String[] args) {
        out.println("MochaPages received=" + received + " rejected=" + rejected
                + " accepted=" + accepted + " last=" + lastMode + " windows=" + windowChanges);
    }

    private void publish(String mode) {
        lastMode = mode;
        sendBroadcast(new Intent("org.kustom.action.SEND_VAR")
                .setPackage("org.kustom.wallpaper")
                .putExtra("org.kustom.action.EXT_NAME", "mocha")
                .putExtra("org.kustom.action.VAR_NAME", "page")
                .putExtra("org.kustom.action.VAR_VALUE", mode));
    }

    @Override public boolean onUnbind(Intent intent) {
        publish("WAIT");
        return super.onUnbind(intent);
    }

    @Override public void onInterrupt() {}
}
