# Issuer brand icons maintenance

Issuer brand icons use one shared lookup catalog in `sharedLib`:

- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/presentation/issuer/IssuerIconCatalog.kt`

The current v1 icon keys are:

- `amazon`
- `atlassian`
- `cloudflare`
- `discord`
- `dropbox`
- `facebook`
- `github`
- `gitlab`
- `google`
- `instagram`
- `linkedin`
- `meta`
- `microsoft`
- `paypal`
- `reddit`
- `shopify`
- `slack`
- `steam`
- `stripe`
- `twitch`
- `x_twitter`
- `yahoo`
- `placeholder`

## Source of truth

Brand assets come from **Font Awesome Free Brands 7.3.1**. The three bundled OTFs are
unmodified copies of `otfs/Font Awesome 7 Brands-Regular-400.otf` from the
[upstream desktop release](https://github.com/FortAwesome/Font-Awesome/releases/tag/7.3.1).
The upstream SIL OFL 1.1 license is preserved in
`licenses/fonts/FontAwesome-Free-LICENSE.txt` and bundled with each app's font
resources. All 22 issuer glyphs in `IssuerIconCatalog` are present in this font.
Compose Multiplatform, Android font resources, and Apple's custom font APIs support
OTF fonts; resource accessor names are unchanged.

- Compose Multiplatform font: `composeApp/src/commonMain/composeResources/font/fa_brands_400_regular.otf`
- Wear OS font copy: `watchApp/src/main/res/font/fa_brands_400_regular.otf`
- watchOS font copy: `iosApp/watchApp/Fonts/fa_brands_400_regular.otf`
  - Register in `iosApp/watchApp/Info.plist` under `UIAppFonts`.
  - SwiftUI must use the font PostScript name: `FontAwesome7Brands-Regular`.
  - watchOS glyph lookup should come from `IssuerIconCatalog.shared.glyphForIconKey(iconKey:)` via `TwoFacKit`.

The placeholder is intentionally drawn in code as a circled `?` so all platforms can share the same fallback behavior without shipping a second non-brand icon font.

Issuer matching is intentionally derived from the current `issuer` value at UI or sync time. Stored account records do not persist a matched icon key, so catalog updates can change icon selection without any secrets-store migration.

## Adding a new issuer

1. Add or extend aliases in `IssuerIconCatalog.normalizeIssuer()` / `issuerToIcon`.
2. Point those aliases at the stable `iconKey` string you want to use.
3. Add the matching Font Awesome glyph string in `glyphForIconKey`.
4. Ensure the brand glyph exists in `fa_brands_400_regular.otf`.
5. If the issuer should sync to watchOS, no extra mapping is needed because `WatchSyncAccount.issuerIconKey` is derived from the shared catalog when the sync snapshot is produced.
6. Run:
   - `./gradlew --no-daemon :sharedLib:allTests :sharedLib:updateLegacyAbi`
   - `./gradlew --no-daemon :composeApp:compileKotlinMetadata`

## Notes

- `composeApp`, `watchApp` (Wear OS), and `iosApp/watchApp` (watchOS) intentionally keep separate copies of the Font Awesome Brands TTF because the modules are independent and do not share a resource pipeline.
- Unknown or blank issuers must continue to resolve to `placeholder`; do not add UI-local issuer matching or alias tables.
