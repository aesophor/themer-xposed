package com.q25.iconchanger;

import android.graphics.fonts.FontStyle;
import android.os.LocaleList;
import android.text.FontConfig;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Puts the chosen font in front of the stock ones, which stay as fallback for the characters it lacks. */
final class Fonts {
  private static final String[] GOOGLE_NAMES = {
    "google-sans", "google-sans-text", "google-sans-display", "google-sans-flex"};

  static FontConfig googleSansFlex(FontConfig config, File file) {
    return apply(config, flex(file, 100), flex(file, 75), new ArrayList<>());
  }

  static FontConfig custom(FontConfig config, CustomFont font, File dir) {
    List<FontConfig.FontFamily> chinese = new ArrayList<>();
    // For text without a language the first one is used. With a language, Android prefers the family tagged with it.
    boolean both = font.has(CustomFont.TC) && font.has(CustomFont.SC);
    String traditional = "zh-Hant,zh-Bopo", simplified = "zh-Hans", all = traditional + "," + simplified;
    for (String use : new String[] {CustomFont.TC, CustomFont.SC}) {
      if (!font.has(use)) continue;
      List<FontConfig.Font> fonts = fonts(font, use, dir);
      fonts.addAll(serif(config, use.equals(CustomFont.TC) ? "Hant" : "Hans"));
      chinese.add(family(fonts, !both ? all : use.equals(CustomFont.TC) ? traditional : simplified));
    }
    return apply(config, font.has(CustomFont.LATIN) ? family(fonts(font, CustomFont.LATIN, dir), "") : null,
        font.has(CustomFont.CONDENSED) ? family(fonts(font, CustomFont.CONDENSED, dir), "") : null, chinese);
  }

  /** @param normal and condensed null to keep the stock font */
  private static FontConfig apply(FontConfig config, FontConfig.FontFamily normal, FontConfig.FontFamily condensed,
      List<FontConfig.FontFamily> chinese) {
    List<FontConfig.NamedFamilyList> named = new ArrayList<>();
    Set<String> names = new HashSet<>();
    for (FontConfig.NamedFamilyList list : config.getNamedFamilyLists()) {
      String name = list.getName();
      names.add(name);
      FontConfig.FontFamily first = "sans-serif".equals(name) ? normal : "sans-serif-condensed".equals(name) ? condensed : null;
      named.add(first == null ? list : prepend(first, list));
    }
    if (!names.contains("sans-serif")) throw new IllegalStateException("no sans-serif family");

    // Fallback order for every family: our font, Roboto (first in the stock list), our Chinese font, the other stock ones.
    List<FontConfig.FontFamily> fallback = new ArrayList<>();
    if (normal != null) fallback.add(normal);
    List<FontConfig.FontFamily> stock = config.getFontFamilies();
    fallback.add(stock.get(0));
    fallback.addAll(chinese);
    fallback.addAll(stock.subList(1, stock.size()));

    List<FontConfig.Alias> aliases = new ArrayList<>(config.getAliases());
    for (FontConfig.Alias a : aliases) names.add(a.getName());
    for (String name : GOOGLE_NAMES) {
      alias(aliases, names, name, 400);
      alias(aliases, names, name + "-medium", 500);
      alias(aliases, names, name + "-bold", 700);
    }
    return new FontConfig(fallback, aliases, named, config.getLastModifiedTimeMillis(), config.getConfigVersion());
  }

  private static FontConfig.NamedFamilyList prepend(FontConfig.FontFamily first, FontConfig.NamedFamilyList list) {
    List<FontConfig.FontFamily> families = new ArrayList<>();
    families.add(first);
    families.addAll(list.getFamilies());
    return new FontConfig.NamedFamilyList(families, list.getName());
  }

  private static void alias(List<FontConfig.Alias> out, Set<String> names, String name, int weight) {
    if (names.add(name)) out.add(new FontConfig.Alias(name, "sans-serif", weight));
  }

  /** The stock Chinese fonts for serif text. In our family too, or serif text would get our font as well. */
  private static List<FontConfig.Font> serif(FontConfig config, String script) {
    List<FontConfig.Font> fonts = new ArrayList<>();
    for (FontConfig.FontFamily f : config.getFontFamilies()) {
      if (!f.getLocaleList().toLanguageTags().contains(script)) continue;
      for (FontConfig.Font a : f.getFontList()) if ("serif".equals(a.getFontFamilyName())) fonts.add(a);
      if (!fonts.isEmpty()) break;
    }
    return fonts;
  }

  private static List<FontConfig.Font> fonts(CustomFont font, String use, File dir) {
    List<FontConfig.Font> fonts = new ArrayList<>();
    for (CustomFont.Entry e : font.entries)
      if (e.use.equals(use)) fonts.add(new FontConfig.Font(new File(dir, e.file), null, "Custom",
          new FontStyle(e.weight, e.slant), e.index, e.axes, null));
    return fonts;
  }

  private static FontConfig.FontFamily family(List<FontConfig.Font> fonts, String languages) {
    return new FontConfig.FontFamily(fonts, LocaleList.forLanguageTags(languages), 0);
  }

  private static FontConfig.FontFamily flex(File file, int width) {
    List<FontConfig.Font> fonts = new ArrayList<>();
    for (int slant = 0; slant <= 1; slant++) {
      for (int weight = 100; weight <= 900; weight += 100) {
        String axes = "'wght' " + weight + ",'wdth' " + width + ",'slnt' " + (slant == 1 ? -10 : 0);
        fonts.add(new FontConfig.Font(file, null, "GoogleSansFlex-Regular", new FontStyle(weight, slant), 0, axes, null));
      }
    }
    return new FontConfig.FontFamily(fonts, LocaleList.getEmptyLocaleList(), 0);
  }
}
