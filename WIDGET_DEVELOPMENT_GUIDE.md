# Widget Studio Package Specification — v1 (host 0.2.0)

This file is the contract for AI tools and humans authoring widgets for Widget Studio.
The host is **strict**: anything not listed here is rejected at import with a precise error path.

## Package layout

Create one ZIP. `manifest.json` and `widget.json` must be at the ZIP root (a single wrapper folder is tolerated and stripped).

```text
manifest.json            required
widget.json              required
widget.md                optional  human documentation, never interpreted
logic/main.js            optional  stored, NOT executed in host 0.2.0
config/settings.json     optional  must be a JSON object; reserved for configuration UI
assets/images/*.png|jpg|jpeg|webp   flat, no subfolders
assets/icons/*.png|jpg|jpeg|webp    flat, no subfolders
assets/fonts/*.ttf|otf              accepted, NOT rendered yet (RemoteViews cannot load custom fonts)
```

Any other file (SVG, .so, .dex, nested folders, …) rejects the package. Names use `A-Za-z0-9._-` only.

**Limits:** 100 files · 8 MB total · 256 KB per JSON/MD/JS file · 1 MB per image (≤4096 px) · 2 MB per font ·
200 components · nesting depth 12 · 500 characters per text · 8 distinct images per widget.

## manifest.json

```json
{
  "formatVersion": 1,
  "id": "example.clock",
  "name": "Example Clock",
  "version": "1.0.0",
  "description": "A minimal clock widget.",
  "entry": "widget.json",
  "minHostVersion": "0.2.0",
  "permissions": []
}
```

- `id`: `[a-z0-9][a-z0-9._-]{2,63}`. Importing the same `id` again **updates** the package and repaints its instances.
- `name` 1–60 chars · `version` like `1.2.3` · `description` ≤200 chars · `entry` must be `"widget.json"` · `permissions` must be `[]`.
- `formatVersion` newer than the host supports → rejected with “needs a newer Widget Studio”.

## widget.json

Top-level keys: `schemaVersion` (1), `size`, `style`, `layout`, `logic` (must be `{}` or absent).
`size.minWidth` / `minHeight` are dp (40–1000).

### Theme tokens (top-level `style`)

`background`, `foreground`, `accent`, `cornerRadius` have defaults (`#1B1B1F`, `#E3E2E6`, `#A8C7FA`, `24`).
`background` + `cornerRadius` paint the widget itself. Any other name (`[A-Za-z][A-Za-z0-9_]{0,31}`) is a custom token.
Any style value may be `$tokenName`. Token values cannot reference other tokens.

### Components

`column`, `row`, `box`, `text`, `image`, `spacer`. Names are case-sensitive; unknown names are errors.
Every component may have `style` and `showWhen`. `column`/`row`/`box` take `children`; `text` takes `text`;
`image` takes `src` (`assets/images/x.png`, no URLs) and optional `contentDescription`.

### Style keys (strings or numbers; dp/sp are plain numbers)

| Applies to | Keys |
|---|---|
| all but spacer | `padding`, `paddingHorizontal`, `paddingVertical`, `paddingStart/Top/End/Bottom` (0–128) · `background` · `cornerRadius` (0–64) |
| all | `width`, `height` (`fill`, `wrap`, or 0–1024) · `grow` (`true` = take remaining space in a row/column) |
| spacer | only `width`, `height`, `grow` |
| column, row, box | `alignHorizontal` (start/center/end) · `alignVertical` (top/center/bottom) |
| column, row | `spacing` (0–128) |
| text | `color` · `fontSize` (6–120) · `weight` (normal/medium/bold or 100–900) · `textAlign` · `maxLines` (1–20) |
| image | `scale` (fit/crop/fill) |

Colors: `#RRGGBB`, `#AARRGGBB`, `transparent`, or `$token`.

### Responsive rules

`"showWhen": { "minWidth": 230, "maxHeight": 120 }` (dp; any subset). The component is omitted when the widget's
current size does not match. The root component cannot have `showWhen`.

## Platform notes (Android/Glance limits, not bugs)

- Rounded corners render on Android 12+ (API 31). Older launchers show square corners.
- Text supports normal/medium/bold only; custom fonts are not rendered yet.
- `grow` shares remaining space equally between growing siblings (Glance `defaultWeight`).
- Images are downscaled to 512 px on the long edge (RemoteViews size limit).

## Not available yet

JavaScript execution (`logic/main.js` is stored only), actions/taps on components, `config/settings.json` UI,
remote images, custom fonts, light/dark token variants.
