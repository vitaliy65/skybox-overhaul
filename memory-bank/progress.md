## 2026-12-17 — Patch 05 production cleanup
- User confirmed all temporary fog debug modes visibly worked after the mapped-UBO and matrix-offset fixes. Removed the debug slider/config property, shader debug branches/uniform, diagnostic logger/class, diagnostic-only camera state, and diagnostic localization strings.
- Restored the production UBO to 160 bytes and retained the working `MAP_WRITE` upload and explicit matrix-buffer position handling. Kept only one-time error logging for post-chain failures.
- Runtime verification is based on the user's `latest(5).log`: modes 0/1/2/3 were observed with `uniformMapWrite=true`; no `post_chain_add_failed` entries. Gradle/GLSL compilation not run here.

## 26.1: Diagnostic uniform-upload correction (2026-12-17)
- Логи подтвердили `debug=1`, `2`, `3`, `pass_added`, активный depth и UBO 176 bytes, но пользователь сообщил, что изображение не меняется.
- Исправлен путь обновления custom uniform: динамический блок создаётся с `GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE` и записывается через `CommandEncoder.mapBuffer`, вместо прежнего `USAGE_COPY_DST` + `writeToBuffer`. Это соответствует используемому в Minecraft 26.1 паттерну динамических uniform для `PostPass.customUniforms`.
- Добавлена runtime-проверка, что в `AtmosphereData` записано ровно 176 bytes, и логирование MAP_WRITE capability.
- Не проверено: Gradle/GLSL/Minecraft runtime. Пользователь должен повторить debug 1→2→3; теперь если pass выполняется, режим 1 обязан показать magenta.

## 2026-12-17 — Temporary atmospheric fog diagnostic patch
- Added in-game `precipitationFogDebugMode` slider (0–3) on the Weather page. Modes: normal, magenta pass marker, depth visualization, fog-mask visualization.
- Added throttled `[Skybox Fog Diagnostic]` logging for weather gate inputs, post-chain resolution, pass count, dynamic UBO presence/size, render target dimensions and depth attachment; exceptions now include stack traces.
- Exposed camera biome precipitation, sky light and submerged/exposed state on `SkyboxState` for diagnostics.
- Extended `AtmosphereData` consistently across JSON, GLSL and Java to 176 bytes with `DebugParams`.
- Passed pure Java `SkyboxConfig` and `PrecipitationFog` self-checks; JSON parse checks passed. Not yet built with target JDK 25, GLSL-compiled or run in Minecraft.

## 26.1: Patch 05 — atmospheric sky-ray and horizon continuity (2026-12-17)
- Тот же post-effect теперь применяет туман к clear-depth sky pixels: ray восстанавливается через inverse projection и переводится в world space через inverse `CameraRenderState.viewRotationMatrix`; плотность плавно убывает от мирового горизонта к зениту.
- В `worldRay.y == 0` sky fog математически совпадает с полной дальностью terrain fog; используется общий `FogColor`, поэтому не появляется отдельная цветовая полоса и профиль корректен при наклоне камеры.
- `AtmosphereData` UBO расширен с 96 до 160 байт; новые render classes и mixins не добавлялись. Высотный профиль плотности и пространственный шум перенесены в Patch 06.
- Проверено: self-check `PrecipitationFog.skyRayFogAmount`, расчёт UBO std140 (160 bytes), JSON и `git diff --check`. Не проверено: Gradle/GLSL compile и Minecraft/Sodium runtime.

## 26.1: Patch 04 — depth-based precipitation fog (2026-12-17)
- Добавлен mod-owned post-effect в штатный level frame graph: main color+depth, analytical depth reconstruction через inverse projection и атмосферное смешивание, final blit обратно в main. UBO обновляется каждый кадр через `PostPass.customUniforms`; depth clip range учитывает `GpuDevice.isZZeroToOne()` (26.1 использует стандартный, не reversed-Z depth).
- `FogRendererMixin` отключает оба vanilla geometry fog канала только при открытых осадках Overworld, после финальной установки vanilla `renderDistanceEnd`. Вода/лава и другие измерения не меняются. Старые rain/snow плоские dome meshes удалены; общий sky haze сохранён.
- Ограничение первого этапа: clear-depth пиксели не меняются; sky-ray и согласованный атмосферный слой над горизонтом запланированы на Patch 05. Прозрачные объекты, не записывающие depth, могут использовать глубину ближайшей непрозрачной поверхности.
- Проверено: Java self-check `PrecipitationFog`, JSON mixin/post-effect, схема main color/depth → swap → main, std140 UBO (96 bytes), `git diff --check`. Gradle не запускался: доступен только JDK 21, проект требует Java 25. GLSL, Minecraft и Sodium runtime не проверялись.

## 26.1: Patch 03 — smooth precipitation-biome transition (2026-12-17)
- Общий render-thread transition на 50 game ticks/2.5 s сглаживает смену snow palette, precipitation visibility и fog-distance strength; учитывает реверс перехода и сухие/закрытые области.
- Terrain fog, `FogData.environmentalStart/End` и sky dome используют один и тот же interpolated state. Rain/snow domes одновременно crossfade'ятся с компенсацией alpha у горизонта.
- `PrecipitationFog` self-check пройден через `javac -Xlint:all` и `java -ea`. Полная Gradle-сборка/запуск игры не выполнены; тестировать в Minecraft пользователю.

## 26.1: Patch 02 — rain/snow fog palettes (2026-12-17)
- Мировой цвет `FogData` теперь тонируется после `SkyPalette` в `AtmosphericFogEnvironmentMixin.getBaseColor`: снежный холодный сине-серый `#B8CADD -> #8298B5`, дождевой нейтральный серый `#A0A39D -> #5F6562`.
- `HorizonHaze` использует два отдельных prebuilt купола с разной per-channel вертикальной кривой; цвет униформы совпадает с captured `SkyboxState.FOG`, поэтому окрашиваются небо и дальний террейн.
- Сохранены дальность/сила Patch 01. Self-check `PrecipitationFog` проходит; Gradle и игра не запускались.

## 26.1: Patch 01 — rain & snow fog (2026-12-17)
- Осадочный туман добавлен отдельным overlay-патчем поверх базовой версии: настраиваемая сила и дальность, локальные `RAIN/SNOW` условия + sky light >= 8 (открытое небо), плавный градиент яркости и alpha по высоте.
- Self-check новой чистой Java-кривой включён в `PrecipitationFog.main`. Игра/Gradle не запускались; пользователь проводит тестирование.

## 26.1: 1.4.1 (порт палитр неба и дымки из 26.3)
- SkyPalette/GlowLayers/clouds ramp5/FogMist(+setHeight)/lang. См. activeContext.md. Не собиралось, в игре не проверено.

## 26.1 -> 1.4.0: паритет с 26.3 (2026-12-12)
- Облака (толщина, fade-out, ванильный слой), BiomeSky, реальные палитры, сумеречные облака, строго Overworld, конфиг. См. activeContext.md. Не собиралось.

## What Works
Ничего не подтверждено в игре самим Claude. Подтверждено пользователем скриншотами: мод загружается и менял вид (после первой версии), но полоса на горизонте осталась.
Проверено запуском: только `SkyPalette` (самопроверка проходит).

## What's Left to Build
- Подтвердить, что `HorizonHaze` v2 выглядит как реальный горизонт (днём, на закате, ночью, в дождь).
- Проверить, что звёзды (`NightSky`) и комета рисуются и мерцают; настроить яркость (мелкие звёзды теперь тусклее ванильных).
- Возможные идеи: падающие звёзды (предложены, не выбраны), млечный путь, ~~северное сияние~~ (есть, анимировано в 1.4.0), настройка палитры, ~~конфиг-файл~~ (сделано в 1.2.0).

## Current Status
Последнее: метеорные потоки (по каждому N-му дню), далёкие грозы в дождь, утренний/послепогодный туман (на хуке `softFogFade`), тёмные доп. облака в грозу; вторая страница настроек «Погода». Игра не запускалась Claude, самопроверки чистых классов проходят (см. activeContext). Версия 1.6.0: настройка мягкого края тумана (`fogTransition`, см. activeContext; игра не запускалась Claude). До этого 1.5.0: у сияния настраиваемая частота змеек, волна высоты, ячейка 8..32 (см. activeContext; игра не запускалась Claude). До этого 1.4.0: анимированное сияние (бегущие волны, мерцание, вспышки) + 5 настроек сияния в Mod Menu; тесты `activity()` на заглушках проходят, игра не запускалась Claude. До этого: версия 1.2.0 (конфиг Mod Menu + полировка; самопроверки SkyPalette/GlowLayers/SkyboxConfig проходят, остальное не собрано Claude). Раньше: версия 1.1.0 (добавлен TwilightGlow, не собран Claude; GlowLayers и SkyPalette проверены самопроверкой). Было: 1.0.0, код написан, не собран Claude. Один архив `skybox-overhaul-26_1.zip`.

## Known Issues
- ~~Полоса на горизонте~~: пользователь подтвердил, что линия ИСЧЕЗЛА после первой версии HorizonHaze (гипотеза про рампу render-distance fog подтвердилась). Старое описание: видна плоская бледная зона от земли до ~3.8° над горизонтом, верхняя граница резкая. Гипотеза: диск неба шире дальности прорисовки, и всё дальше `renderDistanceEnd` по цилиндрическому расстоянию залито цветом тумана; линия = конец рампы render-distance fog. 3.8° = atan(16/240) для 15 чанков. Гипотеза «skyEnd» была неверной.
- ~~Мусор~~ (убран в 1.1.0): `ExampleMixin` в `src/main` (конфиг main-миксинов не подключён в fabric.mod.json), `ExampleClientMixin` не зарегистрирован, нет `assets/skybox-overhaul/icon.png`, описание в fabric.mod.json говорит про туманность/кубмап.
- Ванильный буфер звёзд всё ещё создаётся (не рисуется).
- Кометы могут оказаться под горизонтом всю ночь (орбита случайная).

## Decision History
1. Старт: идея ночного кубмапа через Skyboxify + миксин, убирающий наклон тумана по взгляду.
2. Палитра по высоте солнца (SkyPalette) + миксины тумана/неба.
3. Попытка убрать полосу через `skyEnd` в `setupFog`: не помогло, откатил.
4. NightSky (звёзды+комета): выбор пользователя: мерцание+цвета+разный размер, комета, максимально ванильно (квадраты).
5. HorizonHaze v1: слой тумана с плато и smootherstep под дальность прорисовки: линию убрал.
6. HorizonHaze v2 (по замечанию «не как в жизни»): свой полный градиент, дымка плотнее всего у горизонта и спадает экспоненциально за ~20° (не проверено пользователем).
7. TwilightGlow (v1.1.0): по просьбе «закат красивее и дальше»: 5 слоёв, высота до ~70°, венерин пояс; превью смоделировано в Python и осмотрено.

## 26.1: Diagnostic 03 — fix matrix serialization (2026-12-17)
- `latest(4).log` showed a hard failure on every attempted frame: `AtmosphereData wrote 48 bytes; expected 176`, thrown before `PostChain.addToFrame`; hence no debug mode could visibly change the frame.
- JOML's `Matrix4f.get(ByteBuffer)` uses absolute writes and does not update `ByteBuffer.position()`. Both matrices were written without advancing the writer position; the 3 vec4s only accounted for the reported 48 bytes, and later matrix writes overlapped fields.
- Added `putMatrix`: write at `data.position()` via `matrix.get(offset, data)`, then advance exactly 64 bytes. The two matrices + three vec4s now preserve the expected 176-byte std140 layout.
- Not yet verified in Minecraft. Runtime confirmation is required; build and GLSL validation not run in this environment.
