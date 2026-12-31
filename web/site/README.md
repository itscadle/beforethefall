Static site generator for Void's documentation and GitHub pages.

## Optional classic website theme

The existing static website generator supports a classic presentation:

```
./gradlew :web:site:run --args="--theme=classic"
```

On Windows, use `gradlew.bat` instead of `./gradlew`. To select the classic presentation on every native build, set `web.site.theme=classic` in the operator-local root `game.properties`. An explicit `--theme=modern` overrides that setting for one build.

Both builds generate the same public filenames and consume the existing stock API and webclient. The classic front page uses existing Void artwork and original CSS by default. An optional local image pack can restore the historical masthead, stone trim, parchment and illustrated tiles. No historical artwork is included in this repository. The live world count comes from the native world-info API on the same origin and reports unavailability rather than fabricating a count when the server cannot be reached.

Enable the original web server with the existing `web.server.enabled` setting when desired. Nothing changes its default, the game server launcher, storage, protocol, or shutdown. There is no new runtime service, package, or dependency. Account management and authentication are unchanged.

### Optional local historical artwork

The generator also accepts `--art=<folder>` with the classic theme. Use your own authorized local image files in that folder; the expected basenames are defined in ClassicArt.kt. For example:

```
./gradlew :web:site:run --args="--theme=classic --art=/path/to/local/images"
```

Only the explicitly listed image files are copied; scripts, remote URLs and original archive HTML are not imported. Without the image pack the theme still works, using stock Void images. The server itself does not load or require the art directory.

### Hosted world

For an instance's own website, set the following in the root `game.properties` (use your own world name and address):

```properties
web.site.theme=classic
web.site.classic.art=/path/to/local/images
web.site.local.world=true
# Optional: start the hosted browser client in the native lobby (default false).
web.site.local.lobby=true
web.site.local.name=Example
web.site.local.address=example.invalid:43594
```

The hosted world reads the same-origin native API; the public static world directory remains unchanged when this option is off. Missing local artwork falls back to native assets.

### Editable site content

Set the optional root property to an operator-owned JSON file, outside the source checkout:

```properties
web.site.content.path=/path/to/site/content.json
```

Use this example as a starting point. All fields are optional; empty slides/posts use the native defaults.
Image references are filenames of PNG, JPEG, GIF, WEBP or ICO files in the adjacent
`images/` folder. Only referenced, safe filenames are copied. No scripts, credentials, arbitrary
HTML or executable links are accepted. Posts are plain text; paragraphs are separated by blank lines.
Categories are `news`, `dev`, and `articles`. A post can instead link to an existing page.
The Quick Poll panel links to an operator-provided poll; it does not pretend to record votes locally.
The default project links remain unchanged unless a particular URL is overridden.

```json
{
  "name": "Example Realm",
  "tagline": "Explore the 2011 era",
  "description": "A community-hosted world",
  "favicon": "icon.png",
  "logo": "logo.png",
  "links": {
    "https://github.com/GregHib/void": "https://example.org/source",
    "https://github.com/GregHib/void/releases": "https://example.org/download",
    "https://github.com/GregHib/void/issues": "https://example.org/community"
  },
  "slides": [
    {"title":"Explore","description":"Adventure awaits","image":"banner.jpg","link":"play.html"}
  ],
  "posts": [
    {"id":"welcome","title":"Welcome","summary":"A new world awaits.","body":"Our first post.","date":"9 Jan 2011","category":"news"}
  ],
  "topics": [
    {"title":"Community discussions","link":"https://example.org/forum"}
  ],
  "poll": {
    "question":"What would you like to see next?",
    "choices":["Quests","Minigames"],
    "voteLink":"https://example.org/poll"
  }
}
```

Regenerate with `./gradlew :web:site:run` (Windows: `gradlew.bat :web:site:run`).
Existing native game startup and shutdown are unchanged; the website content is independent.

### Native 634 Grand Exchange item art

The existing upstream renderer creates item icons directly from the local cache:

```
./gradlew :tools:icon:dumpItemSprites
```

This is a separate optional asset-generation task, **never** a startup requirement.
The default output is `build/pages/images/items`, matching existing API URLs. If your
site output directory differs, pass `-Pargs="<cache-dir> <site-output>/images/items"`.
Both ordinary and HD sprites are rendered; missing sprites show category labels rather
than a broken image. No wiki, remote sprite API, or additional runtime dependency is needed.

### Nex boss portrait

The small Nex portrait is cropped from Jagex's archived character profile artwork, [preserved by Darkan](https://wiki.darkan.org/File:Nex_profile.png). It is a bundled static image, not a runtime image request.
