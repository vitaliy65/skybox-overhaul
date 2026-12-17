# Atmospheric fog rendering invariants
- `AtmosphereData` std140 order: `mat4 InverseProjection` (64 bytes), `vec4 FogColor` (16), `vec4 FogParams` (16), `mat4 InverseViewRotation` (64) = 160 bytes. Keep Java write order, post-effect JSON order, and GLSL declaration identical.
- The JSON-created custom uniform is replaced with `UNIFORM | MAP_WRITE` and updated through `CommandEncoder.mapBuffer` before `PostChain.addToFrame`. JOML indexed matrix writes do not advance `ByteBuffer.position()`, so the writer advances by 64 bytes explicitly after each matrix.
- The same post pass handles geometry depth and clear-depth sky rays; depth reconstruction respects the active clip-space depth range.

## 26.1: Patch 04 — depth-based precipitation fog (2026-12-17)
- Новый mod-owned post-effect в штатном level frame graph: main color+depth, analytical depth reconstruction через inverse projection и атмосферное смешивание, final blit обратно в main. UBO обновляется каждый кадр через `PostPass.customUniforms`; depth clip range берётся из `GpuDevice.isZZeroToOne()`.
- `FogRendererMixin` отключает оба vanilla geometry fog канала только при осадках, после установки vanilla `renderDistanceEnd`; жидкости/другие измерения не меняются. Старые rain/snow плоские dome meshes удалены; sky haze сохранён.
- Ограничение: sky clear-depth пиксели остаются без изменений до Patch 05; прозрачные поверхности без depth могут принимать fog по depth фона.
- Проверено: чистая Java self-check `PrecipitationFog`, JSON mixin/post-effect, схема postchain/UBO, `git diff --check`. Не проверено: Gradle (доступен только JDK 21 при целевом Java 25), GLSL и запуск Minecraft/Sodium.

# System Patterns

## Architecture Overview
Всё в `src/client/java/skybox/overhaul/client/`. Миксины тонкие, логика в обычных классах. Пакеты:
- `sky/`: `SkyPalette`, `GlowLayers`, `TwilightGlow`, `HorizonHaze`, `NightSky`
- `cloud/`: `CloudLayers`, `CloudLayerRenderer`, `CloudLighting`, `CloudMotion`, `CloudTextureOverride`
- `config/`: `SkyboxConfig`, `SkyboxConfigScreen`, `SkyboxModMenu`
- `aurora/`, `mixin/`; в корне только `SkyboxOverhaulClient`, `SkyboxPipelines`, `SkyboxState`.

| Файл | Роль |
|---|---|
| `SkyPalette` | Чистая Java (без MC): таблица цветов по высоте солнца `s = cos(sunAngle)`; `fog()` и `sky()`; `main()` = самопроверка (`java -ea SkyPalette.java`). `SkyboxConfig.paletteStrength` (по умолчанию 0.8). |
| `mixin/AtmosphericFogEnvironmentMixin` | (1) `@Redirect` убирает наклон цвета тумана по направлению взгляда (`Vector3fc.dot`), (2) `getBaseColor RETURN` подмешивает `SkyPalette`, затем rain/snow палитру с общим interpolated snow blend. Осадочные диапазоны FogData больше не меняются здесь: их отключает `FogRendererMixin` после финального vanilla distance assignment. |
| `mixin/SkyRendererMixin` | `extractRenderState` TAIL: цвет зенита (`state.skyColor`); `<init>` TAIL: создаёт `NightSky`+`HorizonHaze`; `renderStars` HEAD cancel -> `NightSky.render`; `renderSkyDisc` TAIL -> `HorizonHaze.render`; `close` HEAD. |
| `mixin/FogRendererMixin` | (1) `@ModifyExpressionValue` на `Mth.clamp` внутри `setupFog`: мягкий край вне осадочного режима; (2) после PUTFIELD `FogData.renderDistanceEnd` во время открытых осадков расширяет environmental/render-distance диапазоны до нейтральных значений, чтобы избежать двойного fog до depth-pass; (3) RETURN копирует итоговый цвет в `SkyboxState`. |
| `SkyboxConfig` | Чистый JDK: статические поля настроек, `load/save(Path)` через `Properties`, `reset()`, самопроверка в `main`. Читается вживую рендерерами. |
| `SkyboxConfigScreen` / `SkyboxModMenu` | Экран на ванильных виджетах (3 ползунка %, кнопка-переключатель, Reset, Done) и вход для Mod Menu; сохраняет в `onClose`. |
| `SkyboxState` | Статика render-thread: `FOG` (Vector4f — окончательный цвет terrain fog), `rainBrightness`, `rainLevel`, `precipitationLevel`, `precipitationVisibility`, `snowBlend`. `updatePrecipitation()` синхронизирует общий переход для fog и sky. |
| `SkyboxPipelines` | `NIGHT` (position_color, QUADS, blend OVERLAY=аддитивный, как у ванильных звёзд) и `HAZE` (position_color, QUADS, TRANSLUCENT). Регистрируются через `RenderPipelines.register`, `init()` вызывается из `SkyboxOverhaulClient`. |
| `GlowLayers` | Чистая Java: таблица из 5 слоёв заката (gold, orange, pink, violet, venus): `sigma`, окно `time` по высоте солнца, ключи `elev/rgb/alpha`; `weight()`, `rows()`, `argb()`; `FLIP_SIDE`. Самопроверка в `main`. |
| `TwilightGlow` | Статичный меш слоёв (цвета в вершинах, солнце на +X), каждый кадр: поворот на сторону солнца (после полудня солнце на -X) и один alpha на слой (`weight*rain`). Рисуется после `HorizonHaze` тем же пайплайном `HAZE`. |
| `NightSky` | Заменяет ванильные звёзды (см. ниже) + комета. |
| `HorizonHaze` | Рисует sky-side вертикальный градиент, обычную дымку и вспышки далёкой грозы. Плоские precipitation domes удалены в Patch 04: осадочная дымка геометрии идёт через depth-based post-effect, а атмосферный sky-ray будет добавлен отдельно в Patch 05. |
| `PrecipitationFog` | Чистая Java: strength = precipitation × config × visibility; fog tint with continuous snow blend; palette endpoints (`snow #B8CADD`, `rain #A0A39D`); `Transition` smoothstep over 50 game ticks for visibility and snow amount. `main()` checks color endpoints, transition midpoint/reverse, fade in/out. |
| `AtmosphericFogRenderer` | Добавляет `PostChain` в level `FrameGraphBuilder`: читает `minecraft:main` color/depth, обновляет UBO `AtmosphereData` с inverse projection, цветом, дальностью, debug mode и inverse view rotation, применяет depth-based fog и blit-ит результат обратно в main target. |
| `mixin/PostChainAccessor` / `PostPassAccessor` | Доступ к `PostChain.passes` и `PostPass.customUniforms`, чтобы заменить статический JSON UBO на динамический GPU buffer `UNIFORM | MAP_WRITE`, обновляемый через `CommandEncoder.mapBuffer` каждый кадр. |
| `aurora/AuroraRenderer` | `AFTER_TRANSLUCENT_FEATURES`: патчи 128x128 ячеек (`PATCH_CELLS`) вокруг камеры (кэш, fade-in нового патча), ночной fade 4 с (ночь + холодный биом, если `auroraColdOnly`; выкл. через `auroraEnabled`), анимационные часы `animTime += delta * auroraSpeed`. |
| `aurora/AuroraRibbon` | 8 цепочек столбов на патч, показ по `auroraFrequency`; `heightWave()` = волна высоты (0.6..1.2); `activity(step, phase, localPhase, time, flares)` = яркость одного луча (бегущая волна + мерцание + вспышка), чистая математика; `render` рисует призмы, яркость и высота (±12%) зависят от activity. Позиции не двигаем (щели между соседними гранями). |

## Key Technical Decisions
- **Не переопределять vanilla core shaders.** Для полноэкранной обработки использовать собственный mod-owned post-effect (`assets/skybox-overhaul/post_effect`) через штатные `PostChain`/`FrameGraphBuilder`; собственный fragment shader разрешён и не заменяет `minecraft:core/*`.
- **Градиент = туман**: ванильный шейдер неба смешивает диск (цвет зенита) с цветом тумана к горизонту. Поэтому меняем цвет тумана (горизонт) и цвет диска (зенит), а не геометрию.
- **Мерцание без шейдера**: 16 «корзин» звёзд, у каждой свои freq/phase/depth; одна `RenderPass`, на корзину свой `ColorModulator` (alpha) через `setUniform("DynamicTransforms", slice)` + `drawIndexed(baseVertex,...)`. Слайсы uniform создаются ДО открытия pass.
- **Звёзды**: те же позиции, что в vanilla (RNG seed 10842, тот же порядок вызовов: x,y,z,size, затем `nextDouble` для zRot только в валидной ветке). Размер/яркость/цвет/корзина из второго `Random(4242)`.
- **Комета**: статичный меш (гало, голова, 14 квадратов хвоста с затуханием), положение через матрицу: `rotate(cometOrient).rotateX((p-0.5)*COMET_ARC).rotateY(pi/2)`. Полёт: слот = `gameTime / 1200`, шанс `cometPercent` на слот (`SplittableRandom(slot * golden)`), живёт 400 тиков, дуга 1.2 рад, fade in/out. Константы `COMET_SLOT/LIFE/ARC` в `NightSky`.
- **HorizonHaze**: сферы радиуса 100, 48 сегментов; кольца по высоте с линейной альфой между ними (шаг 1° у горизонта). Цвета берутся из ванильных значений (`state.skyColor` и `SkyboxState.FOG`), т.е. уже зависят от времени суток. Первая версия (плато + smootherstep, масштаб по дальности прорисовки) убрала линию, но давала слишком высокую бледную зону (~25°), поэтому заменена.

## Critical Implementation Paths
Порядок в `LevelRenderer.addSkyPass`: `renderSkyDisc` -> `renderSunriseAndSunset` -> `renderSunMoonAndStars` (внутри `renderSun`, `renderMoon`, `renderStars`) -> `renderDarkDisc`. Haze рисуется сразу после диска (под закатным свечением, солнцем, луной, звёздами).
Туман: `FogRenderer.setupFog` формирует `FogData`; `FogRendererMixin` после финального vanilla `renderDistanceEnd` отключает vanilla geometry fog только в осадочном режиме. После всех main-frame passes `AtmosphericFogRenderer` добавляет собственный `PostChain` до `FrameGraphBuilder.execute()`: main color + main depth -> swap -> main. UBO `AtmosphereData` обновляется через mapped buffer (`USAGE_MAP_WRITE`), а не `writeToBuffer`/`COPY_DST`. `AtmosphericFogEnvironment.getBaseColor` задаёт единый rain/snow tint. Clear-depth sky pixels в Patch 04 оставлены без изменений; sky-ray — Patch 05.


## 26.1: Patch 05 — atmospheric sky-ray and horizon continuity (2026-12-17)
- Тот же post-effect теперь обрабатывает clear-depth sky pixels: восстанавливает view ray с far clip, переводит его в world space через inverse `CameraRenderState.viewRotationMatrix`, и рассчитывает мягкий sky optical-depth по `worldRay.y`. Это сохраняет реальный мировой горизонт при наклоне камеры.
- В точке мирового горизонта sky fog совпадает с максимальным fog terrain на заданной дальности (`1 - exp(-1.7 * strength)`); к зениту плотность экспоненциально затухает. Цвет sky и terrain берётся из одного `FogColor`.
- `AtmosphereData` UBO расширен с 96 до 160 байт: добавлен `InverseViewRotation`; `FogParams.w` передаёт `SKY_RAY_FALLOFF`. Новый второй pass или новый Mixin не добавлялись. Высотная плотность атмосферы и пространственный шум оставлены Patch 06.
- Проверено: self-check профиля sky-ray, std140 offsets/size (160 bytes), JSON и `git diff --check`. GLSL compiler, Gradle build, Minecraft/Sodium runtime не проверялись.
- When serializing JOML matrices into an NIO `ByteBuffer`, remember `Matrix4f.get(ByteBuffer)` is an absolute write and does not advance `position()`. Use `get(offset, buffer)` and explicitly advance by 64 bytes for a mat4, otherwise subsequent std140 fields overlap and a `position()` size check reports only the intervening scalar/vector bytes.
