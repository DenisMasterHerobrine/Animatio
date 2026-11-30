# План порта Animatio на Minecraft 26.3 (Fabric) + IK

> Статус: черновик плана, 2026-11-27. Исходная ветка: `master` (NeoForge 1.21.1, версия 1.0.1).
> Рабочая ветка порта: `port/26.3-fabric`.

## Цели

1. Портировать мод на **Minecraft 26.3, Fabric** (Java 25, Mojang-имена — 26.x не обфусцирован).
2. Работать на **обоих бэкендах — OpenGL и Vulkan** — одним кодом через renderpearl.
3. **Шейдерпаки (Iris) обязательны** → полноценный GPU-путь для OpenGL + Iris.
4. Добавить **IK**: Two-Bone Analytical и FABRIK (3+ костей).
5. Instanced GPU-скиннинг под Vulkan — **отложить до 26.4** (там Vulkan станет API по умолчанию).

## Что проверено в 26.3 (по jar из кэша Gradle)

Источник: `~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar`, Fabric API `0.167.0+26.3`
(`fabric-rendering-v1 27.3.2`).

- Blaze3D переехал в пакет **`com.mojang.renderpearl`**: `api.*` (общий API), `backend.opengl.*`, `backend.vulkan.*`.
- `GpuBuffer`: флаги `USAGE_VERTEX`, `USAGE_INDEX`, `USAGE_UNIFORM`, **`USAGE_UNIFORM_TEXEL_BUFFER`**, `USAGE_INDIRECT_PARAMETERS`, `USAGE_MAP_WRITE`.
  Нет storage-буферов, нет compute-шейдеров (`ShaderType` = только `VERTEX`, `FRAGMENT`), **нет transform feedback**.
- `UniformType`: `COMBINED_IMAGE_SAMPLER`, `UNIFORM_BUFFER`, **`TEXEL_BUFFER`** — замена наших TBO для костей и морфов.
- `VertexFormat.builder(stepRate)` — атрибуты на экземпляр; `RenderPipeline.Builder.withVertexBinding(int, VertexFormat)` — несколько вершинных буферов.
- `RenderPass`: `drawIndexed(…, instanceCount, firstInstance)`, `drawIndexedIndirect`, `multiDrawIndexed`, `pushConstants`, `setUniform(name, GpuBuffer|GpuBufferSlice|GpuTextureView)`.
- `DeviceFeatures.nonZeroFirstInstance()` — не везде; нужен fallback.
- OpenGL-бэкенд: **`GlBuffer.handle()` и `GlStateManager` публичны** → прямой GL (transform feedback) возможен, но только когда устройство — `GlDevice`.
- Сущности: `EntityRenderer<T, S extends EntityRenderState>` → `extractRenderState(...)` + `submit(S, PoseStack, SubmitNodeCollector, CameraRenderState)`.
  В `OrderedSubmitNodeCollector`: `submitCustomGeometry(PoseStack, RenderType, CustomGeometryRenderer)`, `submitItem(...)`, `submitModel(...)`.
- Предметы: `net.minecraft.client.renderer.special.SpecialModelRenderer` (вместо `BlockEntityWithoutLevelRenderer`).
- Игрок: `net.minecraft.client.renderer.entity.player.AvatarRenderer`.
- Fabric API 26.3 (`fabric-rendering-v1`):
  - `FeatureRendererRegistry.register(FeatureRendererType<T>, Supplier<FeatureRenderer<T>>)` — свой feature renderer (пакетная отрисовка за кадр);
  - `FabricOrderedSubmitNodeCollector.submitCustom(SubmitRenderPhase<T>, T)` + `SubmitRenderPhases` (`SOLID`, `TRANSLUCENT_MODELS`, `SHADOWS`, …);
  - `RenderStateDataKey` / `FabricRenderState` — свои данные в ванильном render state;
  - `level.LevelRenderEvents` (`COLLECT_SUBMITS`, `AFTER_SOLID_FEATURES`, `END_MAIN`, …).
  - Также доступны: `fabric-data-attachment-api-v1`, `fabric-networking-api-v1`, `fabric-command-api-v2`, `fabric-resource-loader-v1`, `fabric-client-gametest-api-v1`.

## Iris и шейдеры

- Iris для 26.3 (1.11.5–1.11.7) работает **только на OpenGL**. Под Vulkan шейдерпаков нет
  (неофициальный `iris-vulkan` — экспериментальный, без shadow pass).
- При активном паке Iris подменяет шейдеры своими программами → наш вершинный шейдер со скиннингом **не выполнится**.
  Свои `RenderPipeline` нужно явно назначать через `IrisApi.assignPipeline(...)` (и `assignPipelineShadow`), иначе их геометрия невидима.
- Значит, под Iris нужны **уже скиннированные вершины**:
  1. CPU-скиннинг через ванильные entity `RenderType` — Iris подхватывает сам (включая тени);
  2. transform feedback (порт `FeedbackSkinner`) в `GlBuffer` → отрисовка программой пака. Только OpenGL.
- `IrisCompat` остаётся на рефлексии: детали Iris меняются между версиями.

## Матрица режимов рендера в 26.3

| Ситуация | Путь скиннинга | Этап |
|---|---|---|
| OpenGL + активный шейдерпак Iris | transform feedback (GL), fallback — CPU | 5 |
| OpenGL без пака | CPU | 4 |
| Vulkan | CPU | 4 |
| OpenGL без пака / Vulkan (26.4) | instanced renderpearl | отложено (этап 8) |

**Жёсткое правило:** прямой GL живёт только в одном пакете `client/render/gl/` и включается только при
`device instanceof GlDevice && Iris pack active`. Всё остальное — исключительно renderpearl API.

## Судьба текущего кода

| Код | Строк | Решение |
|---|---|---|
| `anim`, `gltf`, `blockbench`, чистая часть `api` | ~8,7 тыс. | переносится в модуль `core` как есть |
| `SkinKernel`, `CpuSkinner` | ~320 | переносятся; вывод через `VertexConsumer` |
| `CpuBatcher` | ~330 | переписать вывод `MeshData` на `RenderPass` / submit |
| `FeedbackSkinner`, `IrisCompat` | ~740 | **порт** на `GlBuffer.handle()` + Iris 26.3 (этап 5) |
| `InstanceBatcher`, `GpuModelData`, `GpuShaders`, `GpuRenderer` | ~840 | на 26.3 не используются; переписать в этапе 8 (26.4) |
| Рендереры (entity, block entity, item, player), `Attachments`, камера | ~1,2 тыс. | переписать под render state + submit |
| NeoForge-специфика (события, attachments, сеть, конфиг, команды) | ~1 тыс. | заменить на Fabric API |
| Шейдеры `skinned.*`, `skinning.glsl`, `dissolve.*` | — | перенести на GLSL renderpearl (`#include` вместо `#moj_import`) |

---

## Этапы

### Этап 0. Проверочный прототип (2–3 дня)
Отдельный мини-мод Fabric 26.3, цель — снять риски до основной работы.
1. Своя `RenderPipeline` рисует glTF-меш через `submitCustom` + собственный `FeatureRenderer`.
2. Кости через texel buffer; проверка диалекта GLSL (`#include`, uniform-блоки, `samplerBuffer`) на **Vulkan и OpenGL**.
3. На OpenGL + Iris: transform feedback в `GlBuffer` (через `handle()`) и отрисовка программой пака; проверить расширенный формат вершин Iris 26.3.
4. CPU-скиннинг через `submitCustomGeometry` с ванильным entity `RenderType` — виден под паком, отбрасывает тени.

**Критерий:** скиннированный робот виден на Vulkan, на OpenGL и на OpenGL + шейдерпак (с тенями).

### Этап 1. Перестройка репозитория (2–3 дня)
- Ветка `port/26.3-fabric`; `master` остаётся рабочей версией NeoForge 1.21.1.
- Многомодульная сборка:
  - `core` — чистая Java без Minecraft: `anim`, `gltf`, `blockbench`, `api/playable`, `api/playback`, `AnimationController`, `ModelConfig`, тесты, JMH; сюда же IK;
  - `fabric` — Loom, Java 25, Mojang-имена, Fabric API.
- MC-зависимые классы `api` (`Events`, `EventContext`, `MaterialOverride`, `GltfAnimatable`, `AnimatioApi`) делятся на чистое ядро (`core`) и фасад (`fabric`).

**Критерий:** `core` собирается, все текущие JUnit-тесты проходят без Minecraft.

### Этап 2. Платформа без рендера (~1 нед.)

| NeoForge | Fabric 26.3 |
|---|---|
| `@Mod`, event bus, `neoforge.mods.toml` | `fabric.mod.json`, entrypoints `main` / `client` |
| `AnimatioAttachments` | `fabric-data-attachment-api-v1` |
| `AnimatioNetwork` + payloads | `PayloadTypeRegistry`, `ServerPlayNetworking` / `ClientPlayNetworking` (`StreamCodec` остаются) |
| `AnimatioCommand` | `CommandRegistrationCallback` |
| reload listeners, `ServerModelRepository` | `fabric-resource-loader-v1` |
| `ModConfigSpec` (`AnimatioClientConfig`) | своя небольшая JSON-конфигурация |
| `jarJar` (drako, aircompressor) | `include` в Loom |
| звуки и частицы событий | ванильные API 26.3 |

Плюс механические переименования (`ResourceLocation` → `Identifier`, и т.д.).

**Критерий:** выделенный сервер запускается, синхронизация контроллеров и команды работают.

### Этап 3. Основа рендера (~1 нед.)
- `ClientModelManager`, `ImageDecoder` → загрузка в `GpuBuffer` / `GpuTexture` через `GpuDevice` / `CommandEncoder`, без вызовов GL.
- Набор `RenderPipeline` / `RenderType` (solid, cutout, translucent, emissive, dissolve).
- Перенос шейдеров на GLSL renderpearl.

### Этап 4. CPU-путь целиком (1,5–2 нед.) — **Веха A**
- `GltfEntityRenderer`: свой render state (наследование или `RenderStateDataKey`); поза считается в `extractRenderState`, в `submit` — CPU-скиннинг через `submitCustomGeometry` с ванильными entity `RenderType` (Iris подхватывает автоматически).
- `GltfBlockEntityRenderer` → render state + submit.
- `GltfItemRenderer` → `SpecialModelRenderer` (проверить регистрацию из Fabric; возможно, миксин или access widener).
- `GltfPlayerRenderer` → подмена `AvatarRenderer` через `EntityRenderDispatcherMixin`.
- `Attachments` (предмет в руке, броня) → `ItemStackRenderState` / `submitItem`.
- `CinematicCamera`, `CameraMixin`.

**Критерий:** всё, что работает в 1.21.1, рисуется на Vulkan, OpenGL и OpenGL + шейдерпак. **Мод уже можно выпускать.**

### Этап 5. GPU-путь для Iris на OpenGL (1,5–2 нед.)
- Пакет `client/render/gl/`, включается при `GlDevice` + активном паке.
- Порт `FeedbackSkinner`: transform feedback в `GlBuffer` (`handle()`), кости/морфы/`SurfaceFrames` через TBO, состояние — через `GlStateManager`.
- Определение расширенного формата вершин Iris 26.3: `iris_Entity`, `mc_midTexCoord`, `at_tangent`; shadow pass.
- `IrisCompat` — рефлексия, проверка на Iris 1.11.5–1.11.7; `assignPipeline` / `assignPipelineShadow` для своих пайплайнов.
- Полупрозрачные материалы и emissive-слои, как и раньше, — на CPU.
- Вернуть автотест с шейдерпаком `src/dev/shaderpacks/AnimatioTest`.

**Критерий:** перф-автотест (400 роботов) под шейдерпаком не хуже сборки 1.21.1; без пака и на Vulkan — корректный CPU-путь.

### Этап 6. IK в `core` (1–2 нед., параллельно после этапа 1)
- API: `IkChain` / `IkTarget` / `IkSolver`, вес и плавное смешивание с анимацией; применяется после сэмплинга клипов и до скиннинга (`ControllerImpl` / `PoseScheduler`).
- **Two-Bone Analytical**: pole vector, ограничение вытягивания, мягкий предел длины.
- **FABRIK** (3+ костей — хвосты, щупальца, шеи, манипуляторы): ограничения суставов (конус, twist), допуск, лимит итераций.
- Без аллокаций в hot path, JUnit + JMH; описание цепочек в `*.anim.json`.
- Не зависит от версии Minecraft и бэкенда.

### Этап 7. Dev-мод, тесты, документация (3–4 дня)
- Перенос `src/dev` (робот, статуя, тестовые команды).
- `AnimatioAutotest` → `fabric-client-gametest-api-v1`, скриншоты на Vulkan, OpenGL и OpenGL + шейдерпак.
- Демо IK: робот тянется рукой к цели, хвост на FABRIK.
- README: матрица режимов; «на Vulkan шейдерпаков нет — ограничение Iris».

### Этап 8 (отложено до 26.4). Instanced GPU-скиннинг на renderpearl
- Свой `SubmitNode` + `FeatureRenderer` (`FeatureRendererRegistry`): сущности в `submit` только добавляют запись, feature renderer за кадр группирует по модели/материалу и рисует instanced.
- Кости всех экземпляров — кольцевой texel buffer; трансформы экземпляров — вершинный буфер со `stepRate = 1`; `drawIndexed` с `instanceCount`.
- Fallback без `nonZeroFirstInstance` — смещение через push constant.
- Работает на OpenGL без пака и на Vulkan.

---

## Сроки

| Веха | Срок |
|---|---|
| Веха A — мод работает везде (CPU-скиннинг) | ~3,5–4,5 нед. |
| + GPU-путь для Iris на OpenGL | ~5,5–6,5 нед. |
| + IK, dev-мод, документация | ~7–8 нед. |
| Instanced под Vulkan | в рамках порта на 26.4 |

## Риски

1. **Расширенный формат вершин и API Iris 26.3** — меняются между версиями; проверяется в этапе 0, `IrisCompat` на рефлексии.
2. **Диалект GLSL renderpearl под Vulkan** (texel buffers, `#include`) — проверяется в этапе 0.
3. **Прямой GL поверх renderpearl** — renderpearl кэширует состояние GL; после своего прохода состояние нужно восстанавливать через `GlStateManager`.
4. **Регистрация `SpecialModelRenderer` из Fabric** — возможно, понадобится миксин.
5. **26.4: Vulkan по умолчанию** — игрокам с шейдерами придётся выбирать «Prefer OpenGL». Это ограничение Iris; написать в README.
6. **API renderpearl может измениться в 26.4** — весь доступ к GPU держать в 3–4 классах.

## Источники

- Minecraft 26.4 Snapshot 1 — https://www.minecraft.net/en-us/article/minecraft-26-4-snapshot-1
- Порт 26.2 → 26.3 (Fabric/NeoForge) — https://www.linenide.com/docs/porting/26-2-to-26-3
- Iris #3377 (26.3, пакет renderpearl) — https://github.com/IrisShaders/Iris/issues/3377
- Iris PR #3239 (`assignPipelineShadow`) — https://github.com/IrisShaders/Iris/pull/3239
- malilib #165 (свои пайплайны невидимы под Iris без `assignPipeline`) — https://github.com/sakura-ryoko/malilib/issues/165
- Wakes PR #223 (порт на 26.3, `IrisApi.assignPipeline` работает) — https://github.com/Goby56/wakes/pull/223
- EMUtils PR #84 (`IrisPipelines.copyPipeline`) — https://github.com/palethea/EMUtils/pull/84
- iris-vulkan 0.1.0 (неофициальный) — https://github.com/laurensanp/iris-vulkan/releases/tag/vulkan-v0.1.0
