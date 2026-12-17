# Patch 05 production cleanup (2026-12-17)
- User confirmed diagnostic modes 1/2/3 produce their expected visual output. Diagnostic slider, shader branches, `DebugParams`, diagnostic-only camera fields, and per-frame diagnostic logger were removed before Patch 06.
- Production `AtmosphereData` is 160 bytes in std140 order: `InverseProjection` (64), `FogColor` (16), `FogParams` (16), `InverseViewRotation` (64).
- Dynamic uniform upload remains `UNIFORM | MAP_WRITE` via `CommandEncoder.mapBuffer`; matrix writes use indexed `Matrix4f.get(offset, buffer)` and explicitly advance `ByteBuffer.position()` by 64 bytes.
- Atmospheric post-chain errors are logged once until a successful frame is added; expected inactive states return without diagnostic logging. Precipitation fog still uses the normal strength/dimension/sky validity gates.
- User runtime logs confirmed modes 0/1/2/3, `uniformMapWrite=true`, depth texture availability, and no `post_chain_add_failed` after the matrix-offset correction. No claim of Gradle build or automated GLSL compilation.

# Diagnostic patches (historical, removed from production)
- Temporary diagnostic modes were used to validate pass execution, depth visualization, and fog-mask visualization. They are intentionally absent from the production code and config after this cleanup.
- The 176-byte diagnostic UBO and debug shader branches have been removed; only the 160-byte production atmospheric block remains.

# Patch 04 — depth-based precipitation fog (2026-12-17)
- Добавлен отдельный Minecraft 26.1 post-effect `skybox-overhaul:precipitation_fog`, подключённый через `PostChain.addToFrame()` к тому же `FrameGraphBuilder`, до `frame.execute()`. Первый pass читает main color + main depth, пишет во временный `swap`; второй возвращает результат в `minecraft:main`.
- `AtmosphericFogRenderer` каждый кадр обновляет UBO `AtmosphereData` (inverse projection, фактический `SkyboxState.FOG`, сила и дальность). JSON-uniform buffer заменяется writable UBO через accessor к `PostPass.customUniforms`; это необходимо, потому что JSON-значения post-effect статичны после загрузки. Depth unprojection учитывает `GpuDevice.isZZeroToOne()`.
- `FogRendererMixin` после финального `PUTFIELD FogData.renderDistanceEnd` (после vanilla assignment) обновляет актуальное состояние камеры и выключает оба vanilla geometry-fog диапазона только при открытых осадках Overworld. Это предотвращает двойное применение vanilla distance fog и передаёт одинаковые значения terrain renderers/Sodium до копирования `FogData`. Вода/лава не затрагиваются.
- Из `HorizonHaze` убраны старые плоские rain/snow precipitation domes: осадочный fog для геометрии теперь рассчитывается по depth; общий sky gradient/horizon haze и storm flash сохранены. `PrecipitationFog` очищен от мёртвого `shadeColor`, ссылавшегося на удалённые константы.
- Ограничение первого этапа: depth-pass обрабатывает пиксели с геометрией; clear-depth пиксели не меняются. Небесный луч и согласованный атмосферный слой над горизонтом запланированы на Patch 05. Прозрачные объекты, не пишущие depth, могут использовать глубину ближайшей непрозрачной поверхности.
- Проверено: `javac -Xlint:all` + `java -ea PrecipitationFog`; JSON mixin/post-effect; структура 2-pass, sampler depth, порядок main→swap→main и размер std140 UBO (96 bytes); `git diff --check`. Gradle не запускался: в окружении только JDK 21, проект требует Java 25. Minecraft/GLSL/Sodium runtime не проверялись.

# Patch 03 — плавный переход дождь <-> снег (2026-12-17)
- Устранено мгновенное переключение `snowing` и `precipitationLevel` на границе биомов. `SkyboxState.updatePrecipitation()` использует общий `PrecipitationFog.Transition` на render thread; два канала плавно меняются отдельно: видимость осадочного слоя и snow blend.
- Время перехода — 50 игровых тиков (2.5 с), smoothstep с easing in/out. Новая цель стартует от текущего значения, поэтому реверс перехода не делает скачок. Субтиковый шум `partialTicks` между fog/sky hooks зажимается, а не вызывает reset.
- `AtmosphericFogEnvironmentMixin.getBaseColor` использует непрерывный `snowBlend` при тонировании настоящего terrain `FogData`; `setupFog TAIL` использует ту же сглаженную интенсивность для `environmentalStart/End`. `SkyRendererMixin.extractRenderState` синхронизирует shared state.
- `HorizonHaze` теперь рисует оба prebuilt купола с кроссфейдом rain/snow. Поправка alpha-композиции удерживает суммарную непрозрачность у горизонта во время смешения; sky dome и terrain fog не переключаются резко. При выходе в сухой биом/под укрытие интенсивность и дистанция плавно затухают.
- Проверка: `javac -Xlint:all` + `java -ea PrecipitationFog` проходят (палитры, rain/snow midpoint/reverse, fade in/out, сохранение общей opacity). Gradle/Minecraft/Sodium и визуальный результат не проверялись.

# Patch 02 — differentiated rain/snow fog colours (2026-12-17)
- Исправлен источник цвета: `AtmosphericFogEnvironmentMixin.getBaseColor RETURN` теперь после `SkyPalette.fog()` подмешивает отдельный осадочный цвет прямо в `FogData`-цвет. Это цвет, который Terrain FogRenderer сохраняет в `SkyboxState.FOG`; купол `HorizonHaze` берёт тот же итоговый цвет, поэтому дальний террейн и горизонт больше не остаются ванильно-серыми при осадках.
- Палитры: снег — горизонт/terrain `#B8CADD`, верх `#8298B5`; дождь — `#A0A39D` -> `#5F6562`. Ослабление по каждому RGB-каналу сохраняет слегка голубой снежный и нейтрально-серый дождевой оттенок, а не превращает градиент в обычную серую яркость.
- `SkyRendererMixin` запоминает `Biome.Precipitation.SNOW` в `SkyboxState.snowing`; `HorizonHaze` содержит два заранее собранных купола и рисует нужный. Состояние сбрасывается вне Overworld/без skybox. Верхний fade расширен до 70° для более мягкого ухода.
- Сохранены настройки Patch 01 (`precipitationFogStrength`, `precipitationFogDistance`) и прежние `fogTransition`/`morningFog`. Новый цветной слой проходит те же проверки биома/sky light >= 8; жидкости не перекрашиваются.
- Проверка: `javac` + `java -ea PrecipitationFog` проходят. Gradle-сборка и запуск игры не выполнялись; визуальный результат проверяет пользователь.

# Patch 01 — rain & snow fog (2026-12-17)
- Добавлен отдельный слой `PrecipitationFog`: активируется только в биоме с текущими осадками (`RAIN` или `SNOW`) и при sky light >= 8; в пещерах/закрытых помещениях не включается. Сила умножается на уровень осадков.
- `AtmosphericFogEnvironmentMixin.setupFog TAIL` меняет только `environmentalStart/End`, плавно приближая полную видимость к `precipitationFogDistance` (32..512 блоков). Вызов идёт внутри сборки `FogData`, не в позднем `FogRenderer.setupFog` RETURN, поэтому сохраняется ранний путь передачи данных в рендер террейна.
- `HorizonHaze`: добавлен отдельный купол на том же буфере, отдельный от обычной дымки. Его вершины имеют плавный градиент яркости (светлый горизонт -> тёмный верх) и alpha-falloff к зениту. Цвет основан на фактическом цвете тумана мира, так что меняется со временем и погодой.
- Mod Menu / `skybox-overhaul.properties`: `precipitationFogStrength` (0..1, default 0.8) и `precipitationFogDistance` (32..512 blocks, default 192). Старые `fogTransition`, `morningFog`, `morningFogAfterRain` не заменены.
- Проверка: добавлен self-check `PrecipitationFog.main`. Gradle-сборка и запуск игры не выполнялись; визуальное поведение и совместимость с Sodium проверяет пользователь.

## 26.1: версия 1.4.1, порт цветов неба/тумана из 26.3
- Из 26.3 перенесено ТОЛЬКО цветовое/туманное (API 26.1 не тронут): закатная палитра по референсу `FFCD58 -> FF8A50 -> C9404D -> AA5A7F -> 694A7A -> 3F2C59`.
- `SkyPalette`: массивы HORIZON / DAWN_HORIZON / ZENITH / DAWN_ZENITH + комментарий (логика выборки 26.1 осталась своя). `GlowLayers`: новые цвета слоёв. `rendertype_clouds.vsh`: `litColor/shadeColor/underColor` в ramp5.
- `FogMist`: вечерняя/ночная дымка `NIGHT_SHARE = 0.45` от утреннего пика + `setHeight(y)` (гуще в низинах, реже в горах и под землёй). Вызов `FogMist.setHeight(playerY)` добавлен в `SkyRendererMixin.skybox$zenith` (рядом с `BiomeSky.update`). Lang: секция mist = "Atmospheric haze" / "Атмосферная дымка".
- Проверено: javac + самопроверки SkyPalette/GlowLayers/FogMist. НЕ проверено: Gradle-сборка, GLSL-компиляция, игра.

## 26.1 brought to feature parity with 26.3 (as of 2026-12-12), version 1.4.0
- Перенесено из 26.3 (через уже портированную 26.2): облака (толщина, fade-out, плотный низ, переключатель ванильного слоя, storm-слои следуют смещению ванильного), BiomeSky/BiomeGroups + хуки в `SkyPalette.fog/sky` и `SkyRendererMixin`, конфиг и экран (`SkyboxConfig`, `SkyboxConfigScreen`, lang en/ru), `CloudLighting` (две UBO-слова: байт 28 свет, байт 44 форма), шейдеры `rendertype_clouds.vsh/fsh` целиком (реальные палитры, сумеречное освещение по граням, `vertexSolid`), реальные палитры неба, строго Overworld (`SkyboxState.isOverworld`).
- Оставлено 26.1: пакеты (`SkyboxState` и `SkyboxPipelines` в корне, `NightSky` в `sky/`), render-слой (`SkyboxPipelines`, `AuroraRenderer`, `HorizonHaze`, `TwilightGlow`, `NightSky`), `SkyboxOverhaulClient` (`ResourceManagerHelper`, `LevelRenderEvents`), `mapBuffer` через command encoder в `CloudRendererMixin`, `TextureManager/AtlasManager` в init `SkyRendererMixin`, `setScreen`. В `SkyPalette` сохранены собственные 26.1-правки (`dawnStrength`, плавный вечерний сдвиг s).
- Проверено: самопроверки CloudLighting/SkyPalette/GlowLayers/BiomeSky/FogMist/CloudMotion/SkyboxConfig/MeteorShower/DistantStorm проходят. НЕ проверено: Gradle-сборка, GLSL, игра.

## Latest (ванильный слой облаков двигается global offset + свой слайдер)
- Баг: `globalCloudHeightOffset` прибавлялся только в `CloudLayers` (доп. слои), оригинальный слой рисовался с исходным `bottomY`. Фикс в `CloudRendererMixin`: `@ModifyVariable` на `bottomY` (ordinal 0) для не-доп. рендерера = `bottomY + global + vanillaCloudLayerOffset`. TAIL-инжект видит уже сдвинутый `bottomY`, поэтому в `renderAdditional` передаётся `bottomY - global - vanilla` (CloudLayers сам добавляет global, ванильный офсет на доп. слои не влияет).
- Новая настройка `vanillaCloudLayerOffset` (-256..256, дефолт 0), слайдер под «Общий офсет высоты», ключи lang `cloud.vanilla`.
- НЕ проверено: сборка и игра (в среде Claude нет Minecraft/Gradle-зависимостей); предположение, что TAIL-`bottomY` = изменённое значение (как уже работает с часами облаков).

## Latest (грозовые тучи: небо закрывается в дождь и грозу)
- Два плотных слоя `clouds_storm_1.png` (~75% покрытия, дождь) и `clouds_storm_2.png` (~92%, гроза), генератор `tools/generate_storm_clouds.py` (бесшовный FFT-шум, бинарная альфа 256x256 как у остальных масок). `CloudLayers`: `STORM_LOW` (+16 блоков над ванильным слоем) и `STORM_HIGH` (+32), рисуются ПЕРЕД средним/верхним; прозрачность = `CloudLighting.stormCover(rain, thunder, SkyboxConfig.stormClouds)` (плавно, не рисуются при <0.01), цвет через `stormShade`. Настройка `stormClouds` (0..1, дефолт 0.8, 0 = выкл), слайдер на странице «Погода» (левая колонка, «Грозовые тучи»).
- Проверено Claude: самопроверки (`stormCover`: сухо = 0, дождь = только первый слой, гроза = оба, плавность), конфиг; превью масок осмотрено. НЕ проверено: игра (высоты +16/+32, видимость окон в слоях, цена трёх-пяти CloudRenderer в кадре).

## Latest (метеорные потоки, далёкие грозы, утренний туман, шторм-тень для доп. облаков)
- `sky/MeteorShower` (чистая Java): день потока = `(gameTime/24000 + 1) % meteorShowerEveryDays == 0`; радиант дня (`radiant(day)`, в системе звёзд, y<0 = высоко около полуночи, ponytail: верно, если система звёзд крутится вместе с солнцем); `basis()` = ориентация полёта по большому кругу из радианта. `NightSky`: `rollComet` на потоке повышает шанс (`cometBoost`) и стартует у радианта; `rollMeteor` = падающие звёзды (слот 20 тиков, полёт 30 тиков, дуга 0.7 рад, тот же меш кометы); общий `flightSlice`, поля `arcStart/arcLen`. Вне потока `rollComet` ведёт себя как раньше (те же вызовы RNG).
- `sky/DistantStorm` (чистая Java, без состояния, слот 100 тиков): 2-3 импульса вспышки по номеру слота; `chance(freq, rain)`. `HorizonHaze`: третий меш в том же буфере (пятно света, гаусс по азимуту 32 градуса, высота ~11 градусов), поворот `rotateY(azimuth)`, цвет (0.80,0.85,1.0), альфа = power*яркость*(0.35..1 ночью)*0.75; только при `rainLevel >= 0.3`.
- `sky/FogMist` (чистая Java): `dawn()` (утро, пик на восходе, нет с ~45 градусов), мокрота `wet` (держит пик, сохнет за 6000 тиков), `strength()` вызывается из `FogRendererMixin.skybox$softFogFade` (на том же хуке, что мягкий край): `fade = lerp(mist, fade, max(fade, end*0.95))`. Только когда `SkyboxState.skyboxActive` (не Nether/End). `HorizonHaze` берёт `FogMist.current()` для второго прохода дымки.
- Облака: `CloudLighting.stormCap/stormShade` (тестируются): потолок яркости как у vanilla (дождь x0.62, гроза ещё x0.24), без двойного затемнения; `CloudLayers.renderAdditional` вместо старого `tintForRain` (тот реагировал только на дождь, на грозу нет). `SkyboxState.thunderLevel` берётся из `level.getThunderLevel(partialTicks)` в `SkyRendererMixin`.
- Конфиг: `meteorShowerEnabled/EveryDays(2..30)/Intensity`, `distantStormEnabled/Frequency/Brightness`, `morningFog` (0 = выкл), `morningFogAfterRain`. Экран: вторая страница «Погода >» (поле `page`, кнопка в футере, `WeatherPanels`). Пресетов нет.
- Проверено Claude: самопроверки SkyboxConfig, MeteorShower, DistantStorm, FogMist, CloudLighting, SkyPalette (javac через `java -m jdk.compiler/com.sun.tools.javac.Main`); синтаксис остальных файлов (нет ошибок кроме отсутствующих символов MC). НЕ проверено: компиляция и игра. Первым делом смотреть: `Level.getThunderLevel(float)`, `Matrix3f(9 floats)` + `Quaternionf.setFromNormalized(Matrix3f)`, раскладка экрана на странице 2, вид вспышек и потока в игре.
- Ограничение тумана: хук двигает только начало рампы (`renderDistanceStart`), конец (`renderDistanceEnd`) не трогаем; предел густоты = туман с 5% дальности. Iris-шейдерпаки не поддерживаются (как и мягкий край).


## Latest (v1.6.0, мягкий край тумана)
- `SkyboxConfig.fogTransition` (0..1, дефолт 0.5, ползунок «Мягкий край тумана», секция «Туман» в правой колонке экрана под сиянием; 0 = vanilla).
- `FogRendererMixin`: `@ModifyExpressionValue` на `Mth.clamp(FFF)F` внутри `setupFog` (это `renderDistanceFogSpan`), НЕ на RETURN: Sodium копирует `FogData` для своего шейдера террейна до нашего RETURN-инжекта, поэтому поздняя правка до Sodium не доходила. `renderDistanceEnd` (линия) не трогаем, `renderDistanceStart` уходит ближе: `fade = min(end, lerp(t, vanillaFade, max(vanillaFade, end*0.75)))`. Нужен MixinExtras `@Local` (идёт с Fabric Loader). Причина про Sodium взята из описания похожего случая (LiquidBounce #9491), исходники Sodium 26.1 не смотрели. Только когда `camera.getFluidInCamera() == NONE` (в воде/лаве свой туман ближе). Примеры при rd=192: t=0 -> 19 блоков, 0.5 -> 82, 1 -> 144. Шейдер не трогаем: переход линейный (как у vanilla), без экспоненты.
- Env-туман (`environmentalStart/End`) не менялся: он про биом/дождь, резкую линию даёт именно пара `renderDistance*`.
- Проверено Claude: `SkyboxConfig` самопроверка (java SkyboxConfig.java), формула в Python. НЕ проверено: игра, экран (раскладка: правая колонка кончается на y=198 < левой 213, высота окна та же).

## Latest (v1.3.1, ревизия v1.3.0: рассвет/закат, ночные облака, молния, скорость/непрозрачность облаков)
- `SkyPalette`: закат и рассвет имеют разные палитры; вечерний сдвиг `s` плавный (без скачка на s=0.5 и в полночь), `DAWN_*` действует всё утро (до s=0.5), не гаснет на 18 градусах.
- `TwilightGlow`: утром золото/оранж ослаблены (`MORNING`), розовый/фиолетовый/пояс Венеры целы. `HorizonHaze`: утренняя дымка = второй проход haze (старый множитель *1.14 клампился до 1 и ничего не делал).
- `CloudMotion` (чистая Java): скорость облаков = сдвиг часов на (speed-1) за прошедший тик, `advance()` в `CloudLayers.endFrame`. Старое `round(gameTime*speed)` прыгало при движении ползунка и дёргалось назад при speed<1. Смещения слоёв (`*_PHASE_OFFSET`) снова константы.
- RU подпись ползунка: «Непрозр.» (ползунок = непрозрачность, 100% = как в vanilla).
- Проверено Claude: самопроверки SkyPalette/GlowLayers/SkyboxConfig/CloudLighting/CloudMotion + проход палитры 1e-5 рад (нет скачков >6/255). НЕ проверено: игра, `@Invoker("getSkyFlashTime")` в `ClientLevelAccessor` (имя метода), шейдер облаков.

## Latest (насыщенный закат по референсу "Sunset of Seven Suns", перенесено из 26.3)
- `SkyPalette`: HORIZON/ZENITH ключи заката: горизонт жёлто-оранжевый -> оранжево-красный, верх малиново-красный -> пурпур -> индиго -> ночь. День и ночь не тронуты.
- `GlowLayers.ALL[0..3]`: насыщеннее и ярче (золото, оранж, малиновый, фиолетовый купол); Belt of Venus без изменений.
- Проверено Claude: самотесты SkyPalette/GlowLayers. НЕ проверено: игра.

## Current Focus
v1.2.0: конфиг через Mod Menu (`SkyboxConfig` + `SkyboxConfigScreen`) и полировка. Ждём запуск в игре и правки пользователя.

## Latest (v1.5.0, змейки сияния: частота, волна высоты, ячейка 8..32)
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


## 26.1: Patch 05 — sky-ray fog
- `AtmosphericFogRenderer` обновляет 160-byte `AtmosphereData`: `InverseProjection`, `FogColor`, `FogParams`, `InverseViewRotation`. Последний вычисляется из `CameraRenderState.viewRotationMatrix` на render thread.
- `atmospheric_fog.fsh` обрабатывает как geometry depth, так и clear-depth sky. Для неба world ray восстанавливается через inverse projection + inverse view rotation; `exp(-max(worldRay.y, 0) * SKY_RAY_FALLOFF)` даёт мягкий атмосферный градиент от горизонта к зениту. На мировом горизонте коэффициент совпадает с max terrain fog.
- `PrecipitationFog.SKY_RAY_FALLOFF = 7.5` передаётся в `FogParams.w` и покрыт self-check'ом. Patch 05 изменяет только существующий post-pass, не добавляет отдельные framebuffer/pass/mixin.
- Не проверено: реальный shader compile, Gradle, игра, Sodium; визуально проверить отсутствие seam при разных pitch/FOV.

# Diagnostic uniform serialization correction (2026-12-17)
- `latest(4).log` identified `AtmosphereData wrote 48 bytes; expected 176` from `AtmosphericFogRenderer.updateUniform`, causing `PostChain.addToFrame` to abort before adding any passes. This explains why all debug modes produced no visible change.
- Root cause: JOML `Matrix4f.get(ByteBuffer)` writes at the buffer's current position but deliberately does **not** advance `ByteBuffer.position()`. Two mat4 writes therefore did not contribute to the writer's position and overwrote earlier fields. The three vec4 writes alone advanced it to 48 bytes.
- Added `putMatrix(ByteBuffer, Matrix4f)` using `matrix.get(offset, data)` and explicitly advancing by 16 floats / 64 bytes. This keeps the std140 order and yields 176 bytes (64 + 16 + 16 + 16 + 64).
- Runtime retest required. No claim of successful Minecraft rendering until the user confirms the debug image; Gradle/GLSL/Minecraft runtime not executed here.
