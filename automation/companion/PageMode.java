package local.mocha.pages;

final class PageMode {
    static String classify(CharSequence source, int x, int maxX, int y, int maxY) {
        if (source == null || !"com.mi.android.globallauncher".contentEquals(source)
                || maxX <= 0 || x < 0 || x > maxX || y != 0 || maxY != 0) return null;
        return x == 0 ? "HOME" : "APPS";
    }
}
