# Building

```bash
./gradlew buildAll
```

Jars land in `versions/<mc>/build/libs/`. Install the plain one — ignore `-sources` and
`-dev`.

**A JDK 25 is required to run Gradle**, not merely to compile: Minecraft 26.1+ ships class
file version 69, and Gradle 9.1+ is needed to run on Java 25. Java 21 alone can build the
1.21.4 target but fails on 26.2.

Verified with Gradle 9.6.1, JDK 25.0.4+7, Loom 1.17.17, Loader 0.19.3, and Fabric API
`0.119.4+1.21.4` / `0.156.0+26.2`.

## How this is put together

```
common/          compiled for every Minecraft version
  core/          plain Java, no Minecraft anywhere. HTTP, models, auth, cache.
  ui/            all layout, drawing and hit testing, via the Canvas interface
versions/1.21.4/ a thin host for old Minecraft
versions/26.2/   a thin host for new Minecraft
```

Roughly 95% of the code is shared. Two decisions carry most of the weight:

**The core never imports Minecraft.** It is ordinary Java, so it compiles once for every
game version and is unit-tested without launching anything.

**The interface is drawn with rectangles and text.** No sprites and no vanilla widgets.
That is the flat look, and it is also the only drawing vocabulary that survived 1.21.4 →
26.2 unchanged — `fill(x1,y1,x2,y2,colour)` is byte-identical on both. The logo is the
sole texture, and it costs one line in each per-version host.

Put new code in `common/src/main/java` by default. `core/**` must never import Minecraft
or Fabric. `versions/<mc>/src/main/java` is only for the thin hosting layer.

## Adding another Minecraft version

One line in `settings.gradle` plus a short `versions/<mc>/build.gradle` naming the Loom
plugin, the Fabric API build and the Java release. Versions between 1.21.5 and 1.21.11
need no new source at all; they are the same API generation as 1.21.4.

## The 26.1 boundary

Minecraft 26.1 is **unobfuscated** and breaks binary compatibility outright. A 1.21.x jar
cannot load on 26.x under any circumstances.

**Loom uses a different plugin id either side of the line.**
`net.fabricmc.fabric-loom-remap` for ≤1.21.11 (needs a `mappings` dependency),
`net.fabricmc.fabric-loom` for ≥26.1 (declaring `mappings` at all *fails* — Mojang no
longer publishes them). Yarn does not exist for 26.x, so the old target uses
`loom.officialMojangMappings()` and both sides see identical class names. That is what
keeps `common/` shareable.

### What moved

| Thing | 1.21.4 | 26.2 |
|---|---|---|
| Draw target | `client.gui.GuiGraphics` | `client.gui.GuiGraphicsExtractor` |
| Draw hook | `render(GuiGraphics,int,int,float)` | `extractRenderState(GuiGraphicsExtractor,int,int,float)` |
| Draw text | `drawString(Font,String,x,y,argb,shadow)` | `text(Font,String,x,y,argb,shadow)` |
| Fill rect | `fill(x1,y1,x2,y2,argb)` | **identical** |
| Screen ctor | `Screen(Component)` | `Screen(Minecraft,Font,Component)` |
| Show screen | `Minecraft.setScreen` | `Minecraft.setScreenAndShow` |
| Mouse | `mouseClicked(double,double,int)` | `mouseClicked(MouseButtonEvent,boolean)` |
| Keys | `keyPressed(int,int,int)` | `keyPressed(KeyEvent)` |
| Chars | `charTyped(char,int)` | `charTyped(CharacterEvent)` |
| Key category | `String` translation key | `KeyMapping.Category` object |
| Fabric keybind | `keybinding.v1.KeyBindingHelper` | `keymapping.v1.KeyMappingHelper` |
| Resource id | `resources.ResourceLocation` | `resources.Identifier` (renamed) |
| Textured blit | `blit(RenderType::guiTextured, …)` | `blit(RenderPipelines.GUI_TEXTURED, …)` |
| Client commands | `command.v2.ClientCommandManager` | `command.v2.ClientCommands` (renamed) |

Inspect the real API rather than guessing — the decompiled jars are in the Loom cache:

```bash
javap -cp ~/.gradle/caches/fabric-loom/26.2/minecraft-client.jar \
  net.minecraft.client.gui.screens.Screen
```

## Gotchas

- Gson comes free from Minecraft's classpath on every target — do not declare it.
- `buildAll` must filter `subprojects.findAll { it.buildFile.exists() }`; `:versions` is a
  bare container with no build task.
- PowerShell reports exit 255 for Gradle even on success, because native stderr becomes an
  ErrorRecord. Read the output, not the exit code.
- Use the **twelve** argument `blit`, not the ten. The short overload reuses the
  destination size as the *source* region, so drawing a 128px texture into a 20px box
  samples a 20x20 corner instead of scaling it.
- Texture smoothing is a resource, not code: a `.png.mcmeta` beside the texture with
  `{"texture": {"blur": true, "clamp": true}}` works on both versions.

## API notes

- `POST /me/media` takes PNG, JPEG, WebP and GIF only, up to 5MB, and converts everything
  to WebP at 2048px. **There is no video endpoint.** Animated GIFs animate only for
  Premium accounts.
- The declared upload content type is checked against the actual bytes and a mismatch is
  refused, so anything that re-encodes an image must return the new type with it.
- **A token's secret contains underscores.** Only the first two are structural
  (`ahub_<12-char prefix>_<secret>`), so use `split("_", 3)`. Splitting on all of them
  refuses real tokens.
- `ApiTransport` refuses a base URL that is not https.
- Commenting and replying are one endpoint separated by an optional `parentId`, and need
  `me:comments:write`, which is not implied by `me:posts:write`.
- `GET /comments/{id}/replies` answers **400 for a reply**, not an empty list. Only ask it
  of a top level comment.
- Minecraft decodes images with stb, which has no WebP support — which is why post images
  cannot be drawn.
- 26.2 ships a Vulkan backend, so `GL11.glReadPixels` is not a valid way to capture the
  frame. The backend-agnostic route is
  `Screenshot.takeScreenshot(RenderTarget, Consumer<NativeImage>)`.
