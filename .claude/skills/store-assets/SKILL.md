---
name: store-assets
description: Generate and review the README's and the Play listing's phone and 10-inch tablet screenshots with scripts/generate-store-assets.sh. Details and traps in .claude/STORE_ASSETS.md.
---

# Store listing assets

Everything is rendered from the real app by Robolectric tests, then captioned and checked by the script. The output goes
into the gitignored `assets/<version>/` (Android's version), and none of it is committed. Read `.claude/STORE_ASSETS.md`
before changing scenes, captions, or the generator.

```sh
scripts/generate-store-assets.sh                     # the screenshots, a few minutes
scripts/generate-store-assets.sh --parts phone       # some of: phone, tablet, icon, feature, video
scripts/generate-store-assets.sh --no-render         # re-caption the last renders, no Gradle
```

`--parts icon,feature,video` makes the Play listing's art: the hi-res icon, the feature graphic (and its README GIF), and the
promo video (which fetches its CC0 music). It checks every file against Play's rules and exits non-zero on a failure.
Intermediate files go to `build/store-assets/`.

## Each change to what the screenshots show

1. Run the script. Look at `contact-sheet.png`.
2. **Send it for review** before anything is pushed, and expect a round or two.
3. Check that `assets/full-description.txt` and `scripts/store-assets/captions.txt` are still true of the app. The
   banned-word rule applies to both.
4. A push to `main` that changes the app refreshes the README's images (`readme-assets.yml`); run it by hand with
   `gh workflow run readme-assets.yml` otherwise.
