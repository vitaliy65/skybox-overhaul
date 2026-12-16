# Active Context

## Latest (закатная палитра по референсу + дымка)
- SkyPalette, GlowLayers, ramp5 в clouds.vsh: FFCD58 -> FF8A50 -> C9404D -> AA5A7F -> 694A7A -> 3F2C59. Зенит в сумерках теперь сливовый.
- FogMist: вечер/ночь = NIGHT_SHARE 0.45 от утреннего пика; setHeight(y): гуще в низинах, реже в горах и под землёй.
- Самопроверки Java OK. Сборка и игра не проверены.

## Latest (строго только Overworld: End/Nether/кастомные измерения полностью ванильные)
- `SkyboxState.isSkyDimension` (`hasSkyLight`) заменён на `SkyboxState.isOverworld(level)` = `level.dimension() == Level.OVERWORLD`. Кастомные измерения с sky light больше НЕ считаются Overworld.
- Закрыты ещё облачные хуки `CloudRendererMixin`: высота (`skybox$cloudHeight`), скорость (`skybox$cloudSpeed`, `skybox$cloudPartialTickSpeed`), альфа/форма/освещение (`writeCloudLighting`: вне Overworld пишет `0.0F` в слово 28 UBO, чтобы не осталось значение от прошлого кадра, и не трогает альфу), доп. слои (`renderAdditionalLayers`, `drawAdditionalLayers`, `...Oit`). Хелпер `skybox$overworld()`.
- `FogRendererMixin.captureFog` вне Overworld не пишет `FOG` и сбрасывает `valid = false`.
- Итого вне Overworld мод: ничего не рисует, не красит и не меняет (туман: цвет, дистанция, мгла, view-tint; небо: зенит, haze, glow, звёзды, веер заката, сияние; облака: высота, скорость, цвет, слои). Состояние `FogMist`/`CloudMotion` при смене измерения не накапливается (resync за >40 тиков).
- Проверено: javac по проекту (ошибок в наших символах нет, остальное - зависимости MC), самопроверки SkyboxConfig/SkyPalette/BiomeSky/GlowLayers/FogMist/CloudLighting/CloudMotion OK. В игре не проверено; `Level.OVERWORLD`/`level.dimension()` взяты по стабильному API.

## Latest (облака «всегда серые» в сумерках: усиление цвета в clouds.vsh)
- Причины серости (найдены разбором кода): (1) ванильный `CloudColor` в сумерки нейтрально-серый (белый `#ccffffff` гасится множителем времени суток), а мой тинт был слабым: потолок 0.82, множитель 0.88, до солнца ~5° `twilight` почти 0; (2) формула умножала цвет на `mix(1, lumBase, 0.5)`, т.е. тёмный серый ваниль заодно тускнил оттенок; (3) `cloudOpacity = 0.25` по умолчанию: цвет облаков занимает лишь четверть пикселя, остальное небо.
- Фикс (только `clouds.vsh`): `tintStrength = clamp(smoothstep(0,0.6,twilight) * mix(0.75,1,horizonInfluence) * 0.96, 0, 0.96)` (цвет начинается раньше и почти заменяет серый на пике); вес `lumBase` 0.5 -> 0.3; рампы `ramp5` насыщеннее; в глубоких сумерках грани затемняются (`-45%` при phase 0.85), чтобы облака не светили ярче неба; плотность: `TWILIGHT_DENSITY = 1.8` -> `alpha = 1 - (1-alpha)^mix(1, 1.8, tintStrength)` (0.25 -> ~0.40 на пике; одна и та же кривая на всех гранях, швов нет; 1.0 = выкл.).
- Превью (серая база 0.5): было грязно-коричневое, стало золото 3..0° -> коралл -3..-5° -> мальва -7° -> фиолет -9..-12°, низ тёмно-фиолетовый. Реальных keyframes cloud_color в сумерках ванили не нашёл (только базу `#ccffffff` и то, что таймлайны её меняют), в игре не смотрелось.
- Валидатор GLSL (glslang со стабами) проходит. Java не менялась.

## Latest (изоляция измерений: мод трогает только измерения со sky light)
- Баг найден аудитом: `AtmosphericFogEnvironmentMixin` (цвет тумана) и `softFogFade` (дистанция тумана) НЕ проверяли измерение, т.е. красили/удлиняли туман и в Незере/Эндере; `SkyboxState.skyboxActive` обновлялся только внутри `renderSkyDisc` и после выхода из Overworld оставался `true` (залипал), как и `sunAngle` для облаков и сияния.
- Фикс: `SkyboxState.isSkyDimension(ClientLevel)` (= `dimensionType().hasSkyLight()`, свежо на каждый вызов, без залипания) стоит в: цвет тумана (+ ванильный view-tint в `@Redirect` для не-sky), дистанция тумана и мгла (`FogMist.clear()` вне sky), звёзды (не отменяем ванильные), haze/glow/aurora, hideVanillaFan, зенит неба (`skybox$zenith` возвращает ванильный цвет), облачное освещение (twilight/moon/lightning = 0 вне sky), `AuroraRenderer.prepare`.
- Что осталось не изолировано сознательно: `CloudLayers.renderAdditional` (доп. слои рисуются только если какое-то измерение само включает облака; в ванили их нет в Незере/Эндере). `captureFog` пишет `FOG/valid` везде, потребители закрыты проверкой.
- Допущение: Nether/End/без sky light = `hasSkyLight() == false`. Измерение с sky light и End-подобным небом (редкий мод/датапак) будет считаться Overworld-подобным по туману.
- Проверено: javac по всему проекту (ошибок вне зависимостей MC нет), самопроверки SkyboxConfig/SkyPalette/BiomeSky/GlowLayers/FogMist/CloudLighting OK. В игре не проверено; `@Local(argsOnly = true) ClientLevel` в `softFogFade` опирается на то, что `setupFog` принимает `ClientLevel` (он уже есть в сигнатуре `captureFog`).

## Latest (облака на рассвете/закате: освещение по граням, clouds.vsh)
- Раздел «Twilight lighting» в `clouds.vsh` переписан: цвет грани = `mix(shade, lit, lit)` из трёх рамп `ramp5` (sun-facing / shaded / underside) по фазе заката `phase` (0 бежевый -> 0.22 золото -> 0.45 роза -> 0.65 мальва -> 0.85 сине-фиолетовый; низ -> тёмно-фиолетовый). Фаза = `(1-warmPhase)*0.85 + 0.20*smoothstep(0.3,0.95,twilight)*warmPhase`. Ориентация: стена к солнцу светлая, от солнца тёмная, боковые между, верх 0.85, низ отдельная рампа; низ стены плавно переходит в цвет низа (нет шва); `glow` = подсветка облаков вокруг солнца; дальняя от солнца часть неба чуть темнее и холоднее. Старые `rim light` и азимутальная рампа убраны. День (twilight = 0) остаётся плоским (патч 0004 не тронут).
- Формат: альбедо (множитель), а не прибавка; ваниль-яркость `lumBase` берётся с весом 0.5, чтобы ночью не светилось. Цвета правятся в `ramp5(...)` прямо в шейдере.
- `CloudLighting`: `sunWarmth` больше не гасит рассвет (×0.28 убрано), одна и та же фаза утром и вечером; `DAWN_STRENGTH = 0.65` (было 0.30) = сила утреннего тона; рассвет холоднее/розовее делает шейдер (`dawn`, 25% к розовому). Самопроверка `CloudLighting` проходит.
- Шейдер прогнан через glslangValidator со стабами `#include`: синтаксис чист. В игре НЕ смотрелось. Предположение: ваниль-цвет облаков в сумерках (`lumBase`) не знаем.
- Fast-облака: только верхняя грань, видят верхний цвет + азимутальное свечение.

## Latest (реальные палитры неба: SkyPalette)
- Заменены 4 массива `HORIZON/ZENITH/DAWN_HORIZON/DAWN_ZENITH` в `SkyPalette` (ключи `S`, день и ночь не тронуты). Источники (из интернета): таблица «высота солнца -> зенит/горизонт» MedAfkir/omarchy-salat#21, 16 фаз сумерек thalida.com (sky-gradient), золотой час designyourway.net / adrian-dev.fr; физика: Zagury «The Color of the Sky», Lynch «Antitwilight» (в сумерках зенит остаётся синим, розовое/красное только у горизонта).
- Главное отличие от прошлой «стилизованной» палитры: зенит на закате был малиновый/пурпурный (0xB93A5E, 0xA874C0), теперь синий -> индиго -> чёрный; тёплое только на горизонте (золото 0xF8B864 -> оранж 0xE0664A -> мальва 0x8E5272 -> индиго). Закатное свечение вокруг солнца по-прежнему рисует `GlowLayers/TwilightGlow` (не тронуты).
- Рычаг, если тёплая полоса кажется тонкой: `HorizonHaze` (9.0 = высота дымки, строка с `Math.exp`). Откат: `git checkout` `SkyPalette.java` или старые массивы из истории.
- Самопроверки SkyboxConfig, SkyPalette, BiomeSky, GlowLayers проходят (javac через `java -m jdk.compiler/com.sun.tools.javac.Main`). В игре НЕ смотрелось.

## Latest (дефолты облаков + аудит оптимизации: патч 0006)
- Новые дефолты в `SkyboxConfig` (поля, `reset()`, самопроверка «missing file = defaults»): `fadeOutClouds = true`, `cloudOpacity = 0.25F`, `cloudThickness = 3.0F` (максимум слайдера). Уже сохранённый `config/skybox-overhaul.properties` их перекрывает: нужен Reset в Mod Menu или удалить файл.
- Прозрачность 0.25 множится на альфу слоя и проходит через кривую плотности низа/стен (патчи 0003/0005): у ванильного слоя база ~0.49, у middle ~0.31, у upper ~0.18.
- Аудит оптимизации: правок кода нет. Самое тяжёлое на CPU: пересборка меша сияния (20 Гц) + `createBuffer` каждую пересборку. Самое тяжёлое на GPU: до 5 полупрозрачных fancy-слоёв облаков в грозу. Идеи (не сделаны, нужна сборка/замер): постоянный GPU-буфер для сияния, отсечение сегментов сияния за спиной камеры, upper/storm_high в FAST, discard при alpha<0.004 в `clouds.fsh`.
- `SkyboxConfig.main` проходит (javac + java -ea). Остальное НЕ компилировалось и не запускалось.

## Latest (боковые грани облаков: патч 0005)
- Скриншот после 0003/0004: низ белый, но у стен голубая полоса и ступенька на стыке с низом. Причина: плотная кривая альфы была только у DOWN-грани и после вертикального fade-out; у основания стены (y=0) альфа оставалась ванильной (~0.5), у низа ~0.85. Дальний fade в `clouds.fsh` у стены шёл от нуля.
- `clouds.vsh`: кривая `1-(1-a)^UNDERSIDE_DENSITY` теперь применяется ДО вертикального fade-out к низу и к стенам (`direction >= 2`, `!useTopColor`, только при `fadeOut`); у основания стены альфа = альфа низа, дальше fade-out как раньше. `vertexSolid` у стены = `1 - faceVertex.y` (1 у основания, 0 наверху) -> дальний fade без ступеньки. Верх (direction 1) и классический стиль не тронуты.
- НЕ компилировалось и не запускалось.

## Latest (плоское затенение граней облаков: патч 0004)
- По фото-референсу (мягкие белые облака без видимых «палочек» и углов): ванильное затенение по направлению (низ 0.7, бока 0.8/0.9, верх 1.0) рисует швы между гранями. В `clouds.vsh` при включённом стиле fade-out (`fadeOut`) цвет грани `mix(face.rgb, 1.0, FACE_SHADE_FLATTEN)`, константа 1.0 (0 = ваниль). Освещение закатом/луной/молнией (после этого места) не тронуто; боковой rim-свет на стене к солнцу остался.
- Включается тем же переключателем «Облака fade-out», что и градиент; классический стиль остаётся ванильным.
- НЕ компилировалось и не запускалось.

## Latest (низ облака непрозрачнее: патч 0003)
- Причина просвета снизу: множатся `CloudColor.a` (~0.8) * прозрачность слоя (middle 0.58, upper 0.32) * `cloudOpacity` * дальний fade в `clouds.fsh` (от нуля расстояния).
- Решение (только альфа, RGB/закат/луна/молния не тронуты): `clouds.vsh` для DOWN-грани (не fast, `!useTopColor`) `a = 1 - (1 - a)^UNDERSIDE_DENSITY` (3.0; 0 остаётся 0, монотонно: ползунок прозрачности, грозовые слои и тонкий верхний слой работают); новый varying `vertexSolid` (location 2); `clouds.fsh`: у низа дальний fade начинается с `UNDERSIDE_FADE_START` (0.55 дальности), у остальных граней как в ванили.
- Слайдера нет: UBO-слово заполнено (см. CloudLighting), параметр = константы в шейдере. Нужен слайдер -> ужимать каналы или искать другое слово.
- Шейдерпаки заменяют оба шейдера, патч на них не влияет. НЕ компилировалось и не запускалось.

## Latest (fade-out облаков сверху: патч 0002)
- Проблема (скрин пользователя): сверху видны только бортики, верх (alpha 0) прозрачный, а низа и дальних бортиков нет В МЕШЕ: сборщик (ваниль/Sodium `buildMesh`) при `ABOVE_CLOUDS` не отдаёт DOWN-грань и эмитит только бортики, смотрящие на камеру (`isNorthEmpty && z>0` и т.д.). Шейдер не может их дорисовать.
- Решение без геометрии: `clouds.vsh`, `FADE_MIN_BELOW=0.0` / `FADE_MIN_ABOVE=0.55`, смешиваются по `cameraAbove = smoothstep(-6,6, -(CloudOffset.y + 0.5*CellSize.y*thickness))` (CloudOffset камеро-относительный). Сверху верх облака ~55% плотности, бортики плавно сходятся к нему, снизу как раньше.
- Вариант B (не сделан): эмитить низ и дальние бортики при взгляде сверху = правка `buildMesh`, который Sodium `@Overwrite`-ит (конфликт миксинов), +вершины/overdraw; культинг граней пайплайна не проверен.
- НЕ компилировалось и не запускалось.

## Latest (fade-out облаков: направление градиента перевёрнуто)
- `clouds.vsh`: было `mix(FADE_MIN, 1.0, faceVertex.y)` (низ облака прозрачный, верх плотный, по скриншотам пользователя). Стало `mix(1.0, FADE_MIN, faceVertex.y)`: основание плотное, к вершине градиент в прозрачность. Верхняя грань целиком = `FADE_MIN` = 0.0 (полностью прозрачная, по просьбе пользователя; было 0.25). Тюнинг: `FADE_MIN`.
- Градиент считается только в нашем `clouds.vsh`: шейдерпаки заменяют шейдер и его не видят. `cloud-thickness-26.3.patch` в корне содержит СТАРОЕ направление (не применять).
- НЕ компилировалось и не запускалось.

## Latest (насыщенный закат по референсу "Sunset of Seven Suns")
- `SkyPalette`: HORIZON/ZENITH ключи заката перекрашены: горизонт жёлто-оранжевый (0xFFC25A -> 0xFF9E2A -> 0xFF6A1E), верх малиново-красный -> пурпур (0xB93A5E -> 0x92306A -> 0x5A2B7A) -> индиго -> ночь. День и ночь не тронуты.
- `GlowLayers.ALL[0..3]`: насыщеннее и ярче (золото 0xFFD040, оранж 0xFF6A00, малиновый 0xE0305E -> 0x80309A, фиолетовый купол), sigma/alpha больше; Belt of Venus без изменений.
- Проверено Claude: самотесты SkyPalette/GlowLayers/BiomeSky/SkyboxConfig проходят; превью палитры по ключам. НЕ проверено: игра. Если слишком ярко: `sunsetIntensity` / `paletteStrength` в Mod Menu или alpha в `GlowLayers.ALL`.

## Latest (26.3: доп. слои облаков не рисовались)
- Причина: в 26.3 `LevelRenderer` рисует только свой `cloudRenderer`: `render(CloudStatus, RenderPass)` (classic) и `renderOit(CloudStatus, OitStage, GpuTextureView, OitRenderPassProvider.Parameters)` (improved transparency). `prepare(7 args)` вызывается из `prepareTranslucents`. У `MIDDLE`/`UPPER` вызывался только `prepare`.
- Фикс: `CloudRendererMixin.skybox$drawAdditionalLayers` / `...Oit` (HEAD обоих методов, пропуск для наших экземпляров) -> `CloudLayers.drawAdditional` / `drawAdditionalOit` (UPPER, потом MIDDLE, потом рисует ваниль = задний план первым).
- UBO `CloudInfo` в 26.3 = 44 байта (`vec4+vec3+vec3`, `Std140SizeCalculator`), padding по смещению 44 нет -> подсветка облаков закатом отключена (лог warn). `rendertype_clouds.*` в 26.3 не используются.
- НЕ проверено: игра; `renderOit` с общими `cloudParams` для 3 слоёв (общий cloud depth), порядок смешивания.

## Latest (краш 26.3: CloudRendererMixin.writeCloudLighting, IndexOutOfBounds)
- `data.putFloat(28/44)` в `skybox$writeCloudLighting` падал: смаппленный `ubo` в 26.3 короче 48 байт (раскладка `CloudInfo` изменилась). Временно: проверка `data.limit() < 48` -> лог один раз с реальным размером + return (освещение облаков выключено).
- Нужно: декомпилированный 26.3 `CloudRenderer` (+ шейдер `clouds.vsh`, раньше `rendertype_clouds`), чтобы портировать раскладку. Наш `rendertype_clouds.*` в 26.3 скорее всего не используется (переименован в `clouds.*`).

## Latest (краш 26.3: getBaseColor теперь Vector3f)
- Краш при входе в мир: `ClassCastException: Vector3f cannot be cast to Integer` в `AtmosphericFogEnvironmentMixin.skybox$palette`. В 26.3 `AtmosphericFogEnvironment.getBaseColor` возвращает `Vector3f` (RGB 0..1), раньше был `int` ARGB.
- Фикс: `CallbackInfoReturnable<Vector3f>`, конвертация Vector3f -> ARGB int -> `SkyPalette.fog` -> новый Vector3f. `SkyPalette` не менялся (всё ещё int).
- НЕ проверено: что компонентов именно 0..1 (не линейное/другое пространство), `FogData.color` всё ещё `Vector4f` (`FogRendererMixin`, `SkyboxState.FOG`), что `@Redirect Vector3fc.dot(FFF)F` в `getBaseColor` до сих пор то самое место (require=1 прошёл на старте, но смысл мог измениться). Если следующий краш в `FogRendererMixin` - смотреть `FogData`.

## Previous (порт на 26.3: renderpearl + общий RenderPass неба)
- Исправлены только: `render/SkyboxPipelines`, `sky/HorizonHaze`, `sky/TwilightGlow`, `night/NightSky`, `mixin/SkyRendererMixin`.
- 26.3: `com.mojang.blaze3d.*` (RenderPass, GpuBuffer(Slice), GpuTextureView, RenderPipeline, PrimitiveTopology, BlendFunction, DepthStencilState, CompareOp, IndexType, VertexFormat) переехал в `com.mojang.renderpearl.api.{commands,buffers,textures,pipeline,vertex}`. `RenderSystem`, `PoseStack`, `BufferBuilder`, `ByteBufferBuilder`, `MeshData`, `DefaultVertexFormat` остались в `blaze3d`.
- `BindGroupLayouts.MATRICES_PROJECTION` удалён: теперь `PROJECTION` + `DYNAMIC_TRANSFORMS`. `RenderPass.setPipeline` берёт `RenderSystem.getCompiledPipeline(pipeline)`. `RenderPipelines.register` не используем (так делают Iris/Sodium), `AURORA_TYPE` (мёртвый) удалён.
- `SkyRenderer` в 26.3 отдаёт один `RenderPass` во все методы: `renderSkyDisc(RenderPass, Vector3fc)`, `renderStars(RenderPass, float, PoseStack)`, `renderSunriseAndSunset(RenderPass, PoseStack, float, Vector4fc)` (сверено по Iris и Darker-Sky 26.3). Свой `createRenderPass` внутри нельзя: `NightSky/HorizonHaze/TwilightGlow.render(...)` теперь рисуют в переданный pass.
- Состояние неба (rain, sunAngle, биом, зенит) теперь считается в `@ModifyVariable renderSkyDisc` (раньше `extractRenderState`, сигнатура в 26.3 неизвестна). `SkyboxState.sunAngle` берётся из `camera.attributeProbe()` как в `AtmosphericFogEnvironmentMixin`.
- Индексы квадов: свой статический буфер `SkyboxPipelines.quadIndices(n)` (общий `getSequentialBuffer` в 26.3 растёт только в начале кадра). Флаги буферов `GpuBuffer.USAGE_VERTEX | USAGE_COPY_DST` вместо магического `32`.
- НЕ компилировалось (нет Maven). НЕ проверено: что `core/position_color` в 26.3 нужны ровно PROJECTION+DYNAMIC_TRANSFORMS; `IndexType.INT`; ленивая компиляция пайплайна без `register`; `Mth.TWO_PI`, `ByteBufferBuilder.exactlySized`.
- Остались на старом API (вне задачи): `aurora/AuroraRenderer` (blaze3d-импорты, `setPipeline(RenderPipeline)`, `info.indexBuffer()` -> `customIndexBuffer`), `mixin/CloudRendererMixin` (`GpuBufferSlice`, target `DynamicUniforms` -> `DynamicGpuData`), шейдеры `rendertype_clouds.*` -> в 26.3 `clouds.*`.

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

## Cloud height offsets fix (2026-11-29)
- Баг: `vanillaCloudLayerOffset` нигде не читался, `globalCloudHeightOffset` не трогал vanilla-слой (его `bottomY` идёт из LevelRenderer напрямую).
- Теперь: `CloudRendererMixin.skybox$cloudHeight` (ModifyVariable на `bottomY`, только для vanilla-инстанса) добавляет global + vanilla offset через `CloudLayers.vanillaBottomY`. Исходная высота кладётся в `skybox$baseBottomY` и отдаётся `renderAdditional`, чтобы доп. слои не наследовали чужие смещения.
- Каждый слой: base + global + свой offset. Storm-слои сидят на vanilla (+16/+32), поэтому следуют за vanilla offset.
- Добавлен `vanillaCloudLayerEnabled`: `render`/`renderOit` vanilla отменяются (`ci.cancel()`) после отрисовки доп. слоёв; `prepare` остаётся (в его TAIL готовятся доп. слои).
- UI: отдельный ползунок «Vanilla layer offset» убран; строка vanilla = переключатель + «Offset», как у Middle/Upper.
- Проверено: self-check SkyboxConfig. Полная Gradle-сборка и игра не запускались.
