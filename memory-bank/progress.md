## 26.2: 1.4.1 (порт палитр неба и дымки из 26.3)
- SkyPalette/GlowLayers/clouds ramp5/FogMist(+setHeight)/lang. См. activeContext.md. Не собиралось, в игре не проверено.

## 26.2: порт обновления 26.3 от 2026-12-12
- Палитры неба, облака в сумерках, строго Overworld. См. activeContext.md. Не собиралось.

## 26.2 update to mod 1.4.0 (ported from 26.3, 2026-12-07)
- Ported cloud thickness, fade-out cloud style, vanilla cloud-layer toggle, updated cloud defaults/UI and localization from 26.3.
- Ported cloud shader behavior to 26.2 shader filenames and Mojang import syntax: underside density, continuous wall/base alpha, fade-out gradient, thickness, flattened face shading, and underside distance fade.
- Adapted custom CloudInfo data to 26.2's 48-byte std140 layout: lighting word at byte 28, shape word at byte 44. Java uses Blaze3D `GpuBufferSlice`; no RenderPearl imports remain in source.
- Retained 26.2 render/event APIs where 26.3's shared RenderPass and OIT methods are not available.
- Pure-Java self-checks pass: SkyboxConfig, BiomeSky, SkyPalette, GlowLayers, CloudLighting. JSON manifests/localizations parse successfully.
- Full Gradle build NOT run: wrapper could not download Gradle 9.8.2 (`services.gradle.org` DNS unavailable). Game launch and shader compilation NOT verified.

# Progress

## What Works
Ничего не подтверждено в игре самим Claude. Подтверждено пользователем скриншотами: мод загружается и менял вид (после первой версии), но полоса на горизонте осталась.
Проверено запуском: только `SkyPalette` (самопроверка проходит).

## What's Left to Build
- Подтвердить, что `HorizonHaze` v2 выглядит как реальный горизонт (днём, на закате, ночью, в дождь).
- Проверить, что звёзды (`NightSky`) и комета рисуются и мерцают; настроить яркость (мелкие звёзды теперь тусклее ванильных).
- Возможные идеи: падающие звёзды (предложены, не выбраны), млечный путь, ~~северное сияние~~ (есть, анимировано в 1.4.0), настройка палитры, ~~конфиг-файл~~ (сделано в 1.2.0).

## Current Status
Версия 1.5.0: у сияния настраиваемая частота змеек, волна высоты, ячейка 8..32 (см. activeContext; игра не запускалась Claude). До этого 1.4.0: анимированное сияние (бегущие волны, мерцание, вспышки) + 5 настроек сияния в Mod Menu; тесты `activity()` на заглушках проходят, игра не запускалась Claude. До этого: версия 1.2.0 (конфиг Mod Menu + полировка; самопроверки SkyPalette/GlowLayers/SkyboxConfig проходят, остальное не собрано Claude). Раньше: версия 1.1.0 (добавлен TwilightGlow, не собран Claude; GlowLayers и SkyPalette проверены самопроверкой). Было: 1.0.0, код написан, не собран Claude. Один архив `skybox-overhaul-26_1.zip`.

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


## Port from 26.1 (2026-11-11)
- Added settings/UI for fog transition, morning/after-rain mist, meteor showers, distant storms, storm cloud cover, and vanilla cloud height offset.
- Added FogMist, DistantStorm, MeteorShower, CloudMotion logic and storm cloud textures.
- Adapted sky haze / distant lightning to this version's rendering path; added storm cloud renderers to the version-specific cloud path.
- Added meteor showers to NightSky while retaining the version-specific render-pass API.
- Pure-Java self-checks pass: SkyboxConfig, SkyPalette, GlowLayers, BiomeSky, FogMist, DistantStorm, MeteorShower, CloudMotion, CloudLighting.
- Full Gradle compile not run: Gradle wrapper cannot download Gradle 9.8.2 because services.gradle.org is unreachable in this environment.
