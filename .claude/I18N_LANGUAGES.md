# LudoPlus: the languages (l10n)

The app ships English alone for now. This is how to add a language, and what DiceFive's Spanish and Arabic taught
(their files, and the tests named below as DiceFive's, are in commit `5423b6c`). How strings work is in `I18N.md`.

## Adding a language

1. **Both strings files.**
   - `app/shared/src/commonMain/composeResources/values-xx/strings.xml` holds the translation. Copy the base; every
     key, `%N$s`/`%N$d` placeholder and markup character (`` ` ``, `*`, `**`) must be present.
   - `app/android/src/main/res/values-xx/strings.xml` holds just `app_name`, so Android lists the language
     (`generateLocaleConfig`, which gives the per-app language setting on 13+; `res/resources.properties` sets
     `unqualifiedResLocale=en-GB`).
   - The app's name reaches strings as `%1$s`; never write it out (`StringResourcesTest`).
2. **`common_locale`**: the BCP 47 tag, with any numerals or region (`es-ES`, `ar-u-nu-arab`). It drives numerals,
   grouping, ordinals, lists, dates, plural forms and direction. Reorder `common_timestamp_pattern` too.
3. **Every CLDR plural category** the language has: Russian `few`/`many`; Arabic `zero`/`two`/`few`/`many`. A missing
   one silently falls back to `other` (`PluralFormsTest` catches it).
4. **`achievement_title_max_length`**, if 38 isn't right for the script. Then render the banner in that language to
   check it fits: a character count only stands in for width.
5. **Sora** holds Latin-1 only (no `œ`, `’`, `…`; `é ñ ¿ ¡ « » ×` are fine). A script wholly outside it falls back to
   the system font: add the locale to `StringChecks.localesOutsideSora`, so the Latin-1 guards skip it.
6. **Run the guards**: `StringResourcesTest`, `AchievementTextTest`, `GameModeTextTest`, and `StyleNamesTest`; and add
   a `<Language>TextTest` of the words that language could get wrong.
7. **Fit.** Bring back a text-fit test (DiceFive's `TextFitTest` drew each screen at 360dp and failed on a broken word),
   or render every screen in the language (`render` skill).
8. **A device pass**, with TalkBack.
9. **The store listing** (`PUBLISHING.md`), under the banned-words rule.

## What worked

- **Settle the glossary first.**
- **Dump, translate, rebuild, validate.** Dump the base as `key|text` lines and translate a couple of hundred at a
    time. Build the XML by script, then validate by script: keys, placeholders, markup counts, title caps, and Latin-1
    in the Sora text. Read the diff.
- **Fit.** A longer language fits by its box growing or its text shrinking (never below 12sp), **never by splitting a
    word**.
- **Follow the language's own capitalisation**: Spanish headings and buttons are sentence case ("Nueva partida").
- **Where English reuses one word for two things** (Rose / Pink), pick distinct translations.
- **Initialisms are transliterated** in non-Latin scripts (D20 → *دي ٢٠*), not re-abbreviated.

## Spanish (DiceFive's)

- **Locale.** Spain, `es-ES`: "34.521" grouping, four-digit numbers ungrouped, ordinals "1.º puesto".
- **Style.** Informal *tú*, `¿ ?` / `¡ !`. Colours: Rose *Rosa antiguo* / Pink *Rosa*.

## Arabic (DiceFive's, right to left)

- **Locale.** Modern Standard Arabic. `common_locale` is `ar-u-nu-arab`, so numbers are Arabic-Indic ("٣٤٬٥٢١"), and the
    layout is mirrored.
- **Plurals.** All six forms; `few` is 3-10 and `many` 11-99. `%N$d` stays in every form (`StringChecks`), so a dual
    that reads better without a number is written with it in brackets.
- **Digits typed into text** are written Western in the source, then converted by script, skipping placeholders. "," as
    thousands becomes "٬", and "%" becomes "٪". By hand, type Arabic-Indic digits directly.
- **Sora** doesn't hold Arabic, so titles and mode names fall back to the system font.
- **Wording.** Style nouns are indefinite, because they slot into a pattern and after ل-. Quotes are «guillemets».
    Signs come first in the string ("+%1$d", "×%1$d"), so they land on the right.
- **Mirroring.** Offsets and `Alignment.*Start/End` mirror; absolute left/right doesn't. Check every screen mirrored.
