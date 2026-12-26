package android.text;
import android.graphics.fonts.FontStyle;
import android.os.LocaleList;
import java.io.File;
import java.util.List;
/** Compile-time copy of the hidden Android 14 API. Not packaged in the APK. */
public final class FontConfig {
    public FontConfig(List<FontFamily> families, List<Alias> aliases, List<NamedFamilyList> named, long modified, int version) {}
    public List<FontFamily> getFontFamilies() { return null; }
    public List<Alias> getAliases() { return null; }
    public List<NamedFamilyList> getNamedFamilyLists() { return null; }
    public long getLastModifiedTimeMillis() { return 0; }
    public int getConfigVersion() { return 0; }
    public static final class Font {
        public Font(File file, File originalFile, String postScriptName, FontStyle style, int index, String variation, String fallbackFor) {}
        public String getFontFamilyName() { return null; }
    }
    public static final class Alias {
        public Alias(String name, String original, int weight) {}
        public String getName() { return null; }
    }
    public static final class FontFamily {
        public FontFamily(List<Font> fonts, LocaleList locales, int variant) {}
        public List<Font> getFontList() { return null; }
        public LocaleList getLocaleList() { return null; }
    }
    public static final class NamedFamilyList {
        public NamedFamilyList(List<FontFamily> families, String name) {}
        public List<FontFamily> getFamilies() { return null; }
        public String getName() { return null; }
    }
}
