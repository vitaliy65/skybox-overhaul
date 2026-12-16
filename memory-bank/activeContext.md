## 26.2: версия 1.4.1, порт цветов неба/тумана из 26.3
- Из 26.3 перенесено ТОЛЬКО цветовое/туманное (API 26.2 не тронут): закатная палитра по референсу `FFCD58 -> FF8A50 -> C9404D -> AA5A7F -> 694A7A -> 3F2C59`.
- `SkyPalette`: массивы HORIZON / DAWN_HORIZON / ZENITH / DAWN_ZENITH + комментарий (логика выборки 26.2 осталась своя). `GlowLayers`: новые цвета слоёв. `rendertype_clouds.vsh`: `litColor/shadeColor/underColor` в ramp5.
- `FogMist`: вечерняя/ночная дымка `NIGHT_SHARE = 0.45` от утреннего пика + `setHeight(y)` (гуще в низинах, реже в горах и под землёй). Вызов `FogMist.setHeight(playerY)` добавлен в `SkyRendererMixin.skybox$zenith` (рядом с `BiomeSky.update`). Lang: секция mist = "Atmospheric haze" / "Атмосферная дымка".
- Проверено: javac + самопроверки SkyPalette/GlowLayers/FogMist. НЕ проверено: Gradle-сборка, GLSL-компиляция, игра.

## 26.2 port of the 26.3 update of 2026-12-12
- Перенесено из 26.3: реальные палитры неба (`SkyPalette`), сумеречное освещение облаков по граням + усиленный цвет/плотность в сумерках (`rendertype_clouds.vsh`: `ramp5`, `TWILIGHT_DENSITY`), `CloudLighting.sunWarmth/DAWN_STRENGTH`, строго Overworld (`SkyboxState.isOverworld`; гейты в `SkyRendererMixin`, `FogRendererMixin`, `AtmosphericFogEnvironmentMixin`, `CloudRendererMixin`, `AuroraRenderer`).
- Оставлено 26.2: Blaze3D, имена `rendertype_clouds.*`, `#moj_import`, два слова UBO (байт 28 свет, байт 44 форма), fog `getBaseColor` возвращает ARGB int. Вне Overworld оба слова UBO пишутся нулём.
- Проверено: самопроверки CloudLighting/SkyPalette/GlowLayers/BiomeSky/FogMist/CloudMotion/SkyboxConfig проходят. НЕ проверено: Gradle-сборка, GLSL-компиляция, игра.

## 26.2 port from 26.3 (requested mod version 1.4.0)
- Preserved the 26.2 Blaze3D render-pass implementation; no `com.mojang.renderpearl.*` imports or descriptors are used.
- Ported 26.3 cloud controls: cloud thickness (0.25..3.0), fade-out style, vanilla cloud-layer enable switch, revised cloud panel layout/defaults, and matching EN/RU labels.
- Ported the 26.3 packed cloud lighting/shape data into the two unused std140 padding words of 26.2's 48-byte `CloudInfo`: lighting at byte 28, thickness/style at byte 44. The 26.2 shader resource names and `#moj_import` syntax are retained.
- Ported underside density, cloud wall fade continuity, flattened directional face shading for fade-out style, above/below fade blending, thickness scaling, and underside distance-fade behavior.
- Ported storm layers to follow the vanilla layer's global + local height offsets; middle/upper layers retain their own independent offsets. Fixed duplicate `CloudMotion.advance()` in `CloudLayers.endFrame()`.
- Vanilla cloud disable path still renders the extra layers before cancelling vanilla's layer.
- Target remains Minecraft 26.2 / Fabric API 0.161.0 / Mod Menu 20.0.3; mod version set to 1.4.0.
- NOT YET VERIFIED: full Gradle build, runtime, shader compilation, and visual cloud behavior. These must not be treated as passed.

# Active Context

## Latest (насыщенный закат по референсу "Sunset of Seven Suns", перенесено из 26.3)
- `SkyPalette`: HORIZON/ZENITH ключи заката: горизонт жёлто-оранжевый -> оранжево-красный, верх малиново-красный -> пурпур -> индиго -> ночь. День и ночь не тронуты.
- `GlowLayers.ALL[0..3]`: насыщеннее и ярче (золото, оранж, малиновый, фиолетовый купол); Belt of Venus без изменений.
- Проверено Claude: самотесты SkyPalette/GlowLayers. НЕ проверено: игра.

## Current Focus
v1.2.0: конфиг через Mod Menu (`SkyboxConfig` + `SkyboxConfigScreen`) и полировка. Ждём запуск в игре и правки пользователя.

## Latest (биомные цвета неба + структура пакетов)
- Новое: `sky/BiomeSky` (чистая Java, самотест) + `sky/BiomeGroups` (MC). Группы: SNOW (температура <= 0.05, как у сияния), OCEAN, DESERT, BADLANDS, SAVANNA, JUNGLE, SWAMP (+mangrove), CHERRY. Остальные без тинта. Цвета мягкие, сила `BiomeSky.STRENGTH` = 0.5 (константа, ползунка нет, добавить если попросят).
- Структура: файлы разложены по пакетам `config/ sky/ night/ cloud/ aurora/ render/ mixin/` (см. README, systemPatterns). `fabric.mod.json`: modmenu-entrypoint = `...client.config.SkyboxModMenu`. `SkyPalette.mix` стал public. Удалены мёртвые `src/main/java` (SkyboxOverhaul, ExampleMixin), `skybox-overhaul.mixins.json` (main), `ExampleClientMixin` (не были подключены).
- Проверено Claude: javac по всем исходникам (ошибок доступа/импортов между пакетами нет, остались только символы MC), самотесты `SkyboxConfig`, `SkyPalette`, `BiomeSky`, `GlowLayers` проходят. НЕ проверено: игра; сигнатуры MC в `BiomeGroups` (`Holder.is(ResourceKey)`, `Holder.is(TagKey)`, `BiomeTags.IS_OCEAN/IS_BADLANDS/IS_SAVANNA/IS_JUNGLE`, `Biomes.DESERT/SWAMP/MANGROVE_SWAMP/CHERRY_GROVE`), `camera`-less выбор биома через `mc.player.blockPosition()` (как у сияния).
- Предыдущее: переключатель солнца/луны = встроенный ресурспак `resourcepacks/celestials` (регистрация `ResourceLoader.registerBuiltinPack` в `SkyboxOverhaulClient`, тоже НЕ компилировалась); кодовая отрисовка светил удалена; тело светил ~2.6-3x меньше ванильного.

## Previous (v1.5.0, змейки сияния: частота, волна высоты, ячейка 8..32)
- `auroraFrequency` (0..1, дефолт 0.4, ползунок «Частота змеек»): патч всегда генерит `MAX_RIBBONS`=8 цепочек, у каждой фиксированный порог `appear`; рисуется, если `appear < frequency`. Живой ползунок, раскладка не перетасовывается. `appearAt[x][z]` заменил `occupied` в `hasCell` (грани между скрытыми и видимыми цепочками не режутся).
- Волна высоты: `AuroraRibbon.heightWave(step, phase, time)` 0.6..1.2, своя длина (18 ячеек) и период (11 с), множится на старую связку высота/activity. Верх луча (а значит и место, где он становится прозрачным) ходит вверх-вниз по цепочке.
- `auroraGridCellSize`: 8..32, дефолт 16 (было 1.5..8, дефолт 3); `PATCH_CELLS` = 128 без изменений.
- Проверено Claude (javac + заглушки MC): `SkyboxConfig` самопроверка, `heightWave` (диапазон, гладкость), частота (0% = ничего, число вершин растёт, раскладка стабильна). НЕ проверено: игра, экран (новый ползунок, `AURORA_ROWS`=8).
- Тюнинг: `HEIGHT_WAVE_MIN/MAX/LENGTH_STEPS/PERIOD`, `MAX_RIBBONS` в блоке `EDIT AURORA HERE`.

## Previous (v1.4.0, анимация сияния + настройки)
- Сияние ожило: `AuroraRibbon.activity()` = бегущая волна вдоль цепочки (~12 ячеек между гребнями, ~7 с) + мерцание каждого луча (2-5 с, 20%) + вспышка раз в ~30 с (~4 с на луче) + «дыхание» высоты ±12%. Выбор пользователя: настроение «живое», один столб = один луч.
- Новые настройки (`SkyboxConfig`, экран в 2 колонки «Небо | Сияние», сияние-опции серые при выключенном): `auroraEnabled`, `auroraColdOnly`, `auroraBrightness` (0..1), `auroraSpeed` (0.25..2), `auroraFlares`. Булевы в конфиге читаются через `bool()`: мусор = дефолт.
- Проверено Claude: `SkyboxConfig` самопроверка + тесты `activity()`/`render` на заглушках Minecraft (границы 0.28..1, без скачков кадр-в-кадр, вспышка ~4 с/30 с). НЕ проверено: игра, `SkyboxConfigScreen` (меняли раскладку; новое: `AbstractWidget.active`, `StringWidget` шириной на обе колонки), визуальный вид в игре.
- Если в игре слишком тускло/резко: константы в блоке `EDIT AURORA HERE` (`WAVE_MIN`, `SHIMMER_DEPTH`, `FLARE_GAIN`, `FLARE_PERIOD` через `FLARE_CYCLE_STEPS/FLARE_SPEED`).

## Previous (v1.3.0, комета-полёт)
- Комета: слот `COMET_SLOT`=100 тиков, шанс `cometPercent` (дефолт 5) на слот, полёт `COMET_LIFE`=400 тиков, дуга 2.4 рад, плавный smoothstep fade (30% вход, 40% выход). Живые кометы из последних `COMET_SLOTS_BACK` слотов рисуются вместе. Без состояния (SplittableRandom от номера слота).
- `cometPercent` теперь «шанс за минуту», дефолт 15 (был 30 «за сутки»). Хвост всегда позади движения (rotateY(pi/2)).
- НЕ компилировалось Claude (только `java -ea SkyboxConfig.java` прошёл). Проверить в игре: скорость, длину хвоста, частоту.

## Previous (v1.2.0)
- Новое: `SkyboxConfig` (чистый JDK, `config/skybox-overhaul.properties`, 4 опции: `paletteStrength`, `sunsetIntensity`, `hideVanillaFan`, `cometPercent`), `SkyboxConfigScreen` (ванильные виджеты, без Cloth Config, применяет вживую, сохраняет в `onClose`), `SkyboxModMenu` (entrypoint `modmenu`), `lang/en_us.json`.
- Убрано: `SkyPalette.STRENGTH`, `GlowLayers.INTENSITY`/`HIDE_VANILLA_FAN`, `NightSky.COMET_PERCENT` (теперь конфиг); мёртвый `main`-entrypoint `SkyboxOverhaul` (src/main/java удалён); заглушки в `fabric.mod.json` (contact, authors).
- Mod Menu: `implementation` в build.gradle + репо Terraformers; в `fabric.mod.json` только `suggests`. Версии: MC 26.1 -> 18.0.2, 26.2 -> 20.0.3, 26.3 -> 21.0.0 (`modmenu_version`).
- Комета: `cometRoll` кэшируется на сутки, порог из конфига сравнивается каждый кадр (ползунок работает сразу).
- НЕ компилировалось Claude: экран использует `AbstractSliderButton`, `StringWidget(...).alignCenter()`, `Button.builder`, `Screen#rebuildWidgets`, поля `font/minecraft/title`, `CommonComponents.GUI_DONE`. Если сборка падает, смотреть сначала их.

## Recent Changes
- Новое: `GlowLayers`, `TwilightGlow`, `SkyboxState.sunAngle`, вызов в `SkyRendererMixin` после haze.
- `SkyPalette`: 10 ключей вместо 9, насыщеннее зенит днём, STRENGTH 0.8.
- Удалено: `ExampleMixin`, `ExampleClientMixin`, main mixin json, Skyboxify (build.gradle, gradle.properties, fabric.mod.json), `tools/`. Добавлена иконка. README переписан.

## Next Steps
1. Пользователь запускает игру: нет ли краша при старте (лог), как выглядит закат. Сторона солнца ПОДТВЕРЖДЕНА по исходникам (FLIP_SIDE=false верно).
2. Тюнинг по скриншотам: `sigma`, `elev` ключи, `alpha` в `GlowLayers.ALL`.
3. Ванильный веер заката отменён миксином `skybox$noFan` (`renderSunriseAndSunset(PoseStack,float,int)`), переключатель `SkyboxConfig.hideVanillaFan`.
4. Подкрутить яркость мелких звёзд и частоту комет.

## Active Decisions & Considerations
- Не писать шейдеры. Не вставлять миксины по неизвестным сигнатурам (`defaultRequire: 1` роняет игру).
- Сторона солнца: sin(sunAngle) > 0 = запад (-X), иначе восток (+X). Подтверждено по `AtmosphericFogEnvironment` и `SkyRenderer.renderSunMoonAndStars` (YP(-90), XP(sunAngle)).

## Important Patterns & Preferences
Новый код минимальный; упрощения помечать `ponytail:`; результат отдавать zip в `/mnt/user-data/outputs/`. Последние сообщения пользователь писал по-английски (отвечать на языке пользователя).

## Learnings & Insights
Полоса зависит от дальности прорисовки, а не от skyEnd. Превью неба удобно считать в Python (формулы те же, что в `GlowLayers`) и смотреть картинкой перед правкой Java.


## Port from 26.1 (2026-11-11)
- Added settings/UI for fog transition, morning/after-rain mist, meteor showers, distant storms, storm cloud cover, and vanilla cloud height offset.
- Added FogMist, DistantStorm, MeteorShower, CloudMotion logic and storm cloud textures.
- Adapted sky haze / distant lightning to this version's rendering path; added storm cloud renderers to the version-specific cloud path.
- Added meteor showers to NightSky while retaining the version-specific render-pass API.
- Pure-Java self-checks pass: SkyboxConfig, SkyPalette, GlowLayers, BiomeSky, FogMist, DistantStorm, MeteorShower, CloudMotion, CloudLighting.
- Full Gradle compile not run: Gradle wrapper cannot download Gradle 9.8.2 because services.gradle.org is unreachable in this environment.
