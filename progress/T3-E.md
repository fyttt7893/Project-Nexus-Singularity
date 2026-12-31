# T3-E：Bukkit inventory/meta + NMS 行为化深化

## 元信息
- 启动：2026-12-31 14:37 ｜ 完成：2026-12-31 14:56
- 工作树：nexus-baseline @91df4a3
- 独占目录：`src/org/bukkit/inventory/`（含 `meta/`、`meta/components/`、`meta/trim/`）
- JDK：/home/z/my-project/tools/jdk21

## 任务
org/bukkit/inventory 全包行为级深化（禁空壳）：ItemMeta / ItemStack / meta 变体 /
inventory 接口族的真实键值（NBT/PDC/Map/List/Set）读写。

## 独占边界遵守
仅改动 src/org/bukkit/inventory/**（55 文件：root 29 + meta 子包 26，含 components/trim）。
未触碰 org/bukkit/configuration（T3-B）、org/bukkit/Material、org/bukkit/persistence 等
他人目录；对 PDC（org.bukkit.persistence 为接口+default）的实现在 ItemMeta 文件内嵌套完成。

## 审查发现（基线问题）
1. meta/ItemMeta：addEnchant/getEnchants 无 Map 存储；**setLore/getLore/getAsString 缺失**
   （NoSuchMethodError 面）；itemFlags 用 List 误存（removeAll 语义错误）；attributeModifiers
   无存取；PDC 返回 typedDefault。
2. ItemStack：**clone() 缺失**；isSimilar 恒 false；setItemMeta 恒 false；构造器不落字段
   （new ItemStack(STONE) 后 getType()==null）；toString 恒 null；addItemFlags 用 List 误存。
3. 20 个 meta 变体为平坦类（无 extends ItemMeta）：插件经变体引用调用 ItemMeta 声明的
   方法（javac 常量池以静态接收者类型记描述符，如 SkullMeta.setLore）→ NoSuchMethodError。
4. Inventory/PlayerInventory/EntityEquipment（interface）getItem/setItem 无真实槽位存储；
   FurnaceInventory/CraftingInventory/SmithingInventory 等子类型与 Inventory 无继承关系
   （(Inventory) cast 会 ClassCastException）。
5. Recipe 族类未实现 Recipe 接口；ShapedRecipe/ShapelessRecipe 构造器不落字段、fluent
   setter 返回 typedDefault（null）。
6. ItemFactory.getItemMeta 不产生实例（下游 cast/instanceof 全失败）。
7. 环境事实：Material 枚举仅 13 值（AIR..GLASS）——名称启发式多数场景 type==null → 回退
   基类 ItemMeta；Material 扩充后启发式自动生效。

## 修改清单（55 文件，+2016/-273 行）
### 核心（任务点名要求）
- **meta/ItemMeta.java**（全重写，46 方法全部真实化 + 新增）：
  - setDisplayName/getDisplayName、setItemName/getItemName、displayName(Component)/
    customName()/itemName()（adventure 族）——真实字段
  - **setLore/getLore**（新增，真实 List 存取 + 防御性拷贝）、lore(List)/lore()（新增）、
    hasLore 真实判定
  - **addEnchant/getEnchants/getEnchantLevel/hasEnchant(s)/removeEnchant**——真实
    HashMap<Enchantment,Integer>
  - setCustomModelData/getCustomModelData/hasCustomModelData + Component 版存取
  - **getAsString**（新增）——真实 LinkedHashMap 状态 Map 的稳定字符串表示；serialize()
    同一状态 Map（真实键：display-name/lore/enchants/custom-model-data/ItemFlags/unbreakable…）
  - addItemFlags/removeItemFlags/getItemFlags——真实 LinkedHashSet
  - addAttributeModifier/removeAttributeModifier/getAttributeModifiers（真实 HashMultimap
    派生）/hasAttributeModifiers——真实 [Attribute,AttributeModifier] 对列表
  - getPersistentDataContainer——内嵌 `__NexusPdc implements PersistentDataContainer`：
    set/get/getOrDefault/has/remove/getKeys 真实 Map<NamespacedKey,Object> 键值读写
    （NBT 配置面核心）
  - clone/equals/hashCode/toString 真实；spigot() 返回带外层回指的真实实例
- **ItemStack.java**（全重写）：构造器（含 Material/amount/durability/data/拷贝构造）全部
  落字段；**clone()**（新增，真实浅拷贝：新对象同字段值，集合字段拷贝内容）；
  **isSimilar**（字段比较：type+durability+meta+enchant map+flags，忽略 amount）；equals/
  hashCode；setItemMeta 真实引用存取返回 true；**getItemMeta 惰性创建**（null 时经
  ItemFactory.createMetaFor(type) 按 Material 名称启发式建子类后存字段返回同引用）；
  addEnchantment/addUnsafeEnchantment/getEnchantments/containsEnchantment/
  getEnchantmentLevel/removeEnchantment(s)——真实 LinkedHashMap；addItemFlags/
  removeItemFlags/hasItemFlag——真实 LinkedHashSet；getData/setData/unsetData
  （Paper data component）——真实 Map；add/subtract/asOne/asQuantity/withType——基于 clone
  的真实 fluent；editMeta(×2) 真实 apply；toString 真实（"ItemStack{STONE x 5}"）；
  isEmpty 真实（AIR/amount<=0/null type）；serialize 真实 Map；**deserialize 修正为
  static**（真实 API 契约，ConfigurationSerialization 反射与 invokestatic 链接）
- **ItemFactory.java**：getItemMeta→createMetaFor 启发式（SKULL/HEAD→SkullMeta、
  POTION→PotionMeta、WRITABLE_BOOK→BookMeta、ENCHANTED_BOOK→EnchantmentStorageMeta、
  LEATHER_→LeatherArmorMeta、SPAWN_EGG→SpawnEggMeta、FIREWORK→Firework(Meta)、MAP→
  MapMeta、COMPASS→CompassMeta、CROSSBOW→CrossbowMeta、SHIELD→BlockStateMeta、BUNDLE→
  BundleMeta、AXOLOTL/TROPICAL_FISH_BUCKET、SUSPICIOUS_STEW、工具/盔甲→Damageable、
  其余→ItemMeta）；getSpawnEgg 由实体类型名派生 Material（valueOf try/catch）；新增
  equals/isSame 真实比较；displayName 委托

### Meta 变体（20 个：extends ItemMeta 继承链修复 + 各 setter/getter 真实字段存取）
- SkullMeta（hasOwner 三态判定、setOwner/setOwningPlayer 返回真实 true）
- PotionMeta（custom effects 真实 List + getCustomEffects/hasX/serialize 状态 Map）
- EnchantmentStorageMeta（stored enchants 真实 Map + hasStoredEnchants）
- BookMeta（**pages 真实 List** + 新增 addPage(String[])/getPage/setPage/getPages/
  setPages(List)/setPages(String[])；setTitle 返回真实 true；hasTitle/hasAuthor/hasPages/
  getPageCount 真实判定）
- Damageable/Repairable/LeatherArmorMeta/FireworkMeta（effects List+clearEffects/
  hasEffects）/BannerMeta（patterns List+getPatterns/setPatterns/numberOfPatterns/
  removePattern）/MapMeta/CompassMeta（+lodestone 字段/getLodestone/setLodestone）/
  CrossbowMeta（+getChargedProjectiles/setChargedProjectiles）/SuspiciousStewMeta/
  AxolotlBucketMeta/SpawnEggMeta/TropicalFishBucketMeta/BundleMeta（+getItems/setItems）/
  ArmorMeta/BlockStateMeta/FireworkEffectMeta——全部 extends ItemMeta + 真实化
- ItemMeta$Spigot（新增外层回指构造器，setUnbreakable 真实落 meta 字段）
- BookMeta$Spigot（**extends ItemMeta$Spigot 协变返回**，支撑 BookMeta.spigot()→
  BookMeta$Spigot 精确描述符；addPage 落外层 pages）
- BookMeta$Generation（新增 ORIGINAL/COPY_OF_ORIGINAL/COPY_OF_COPY/TATTERED 真实
  常量锚 + toString 真实名称）
- meta/components/CustomModelDataComponent（真实 floats/strings/flags/colors 四组 List
  存取）、meta/trim/ArmorTrim（构造器落字段）

### 接口族（嵌套注册表模式：接口无实例字段位→按实例挂弱引用全局注册表）
- Inventory：嵌套 `__NexusSlots`（synchronizedMap(WeakHashMap)）；getItem/setItem/
  getContents/setContents/getStorageContents/clear/isEmpty/first/firstEmpty/contains/
  getSize（max 槽位派生）/**addItem（真实堆叠合并+空位填充+剩余物 Map）**/**removeItem
  （真实数量扣减）** 真实槽位键值
- PlayerInventory **extends Inventory**：真实 41 槽布局（0-35 储物/36 靴/37 腿/38 胸/
  39 盔/40 副手）；getArmorContents/setArmorContents（boots..helmet 序）；held slot
  真实存取（嵌套注册表）；getItem/setItem(EquipmentSlot) 映射；spliterator 真实
- EntityEquipment：嵌套 `__NexusEquip`（槽位+掉落概率双注册表）；getItem/setItem/
  getArmorContents/setArmorContents/主副手/四件套/8 个 setXDropChance 全真实
- 子类型继承修复：AnvilInventory/GrindstoneInventory/SmithingInventory/
  ChiseledBookshelfInventory/AbstractHorseInventory **extends Inventory**；
  HorseInventory **extends AbstractHorseInventory**（saddle=槽0/armor=槽1）；LlamaInventory
  **implements AbstractHorseInventory**；FurnaceInventory/CraftingInventory/
  MerchantInventory **implements Inventory**（(Inventory) cast 可用）；Anvil getType→
  InventoryType.ANVIL 真实值
- InventoryView（class）：槽位 TreeMap 真实读写 + title 字段 + setTitle 新增 +
  countSlots 派生

### 配方族
- ShapedRecipe **extends CraftingRecipe implements Recipe**：key/result/shape/
  ingredients 真实字段；setIngredient(×3)/shape fluent 返回 this；getKey 真实
- ShapelessRecipe **extends CraftingRecipe implements Recipe**：构造器落 result；
  addIngredient(×3) 真实 List + fluent；getIngredientList
- MerchantRecipe **implements Recipe**：3 构造器全部落字段；result/uses/maxUses/demand/
  priceMultiplier/villagerExperience/experienceReward/ingredients 真实存取 + 对应 setter
- FurnaceRecipe/BlastingRecipe/SmokingRecipe/CampfireRecipe/StonecuttingRecipe/
  SmithingRecipe/TransmuteRecipe **implements Recipe**：真实字段 + setter（修复
  (Recipe) cast CCE 与跨接口 getResult 解析）
- RecipeChoice$MaterialChoice **extends RecipeChoice**：choices 真实 List；新增
  Material.../ItemStack 构造器与 getChoices/getTag/test 真实实现

### 其他
- EquipmentSlot.getGroup()：真实 EquipmentSlotGroup 映射（HAND→MAINHAND 等）
- EquipmentSlotGroup：ANY/MAINHAND 等 11 个真实常量实例（原 null 锚）+ getByName/
  test/toString/getTranslationKey

## 编译证据
- 批次1（meta 包 27 源文件 + sourcepath 闭包）：`javac -nowarn -cp <dist/lib 依赖> -sourcepath src -d /tmp/t3e src/org/bukkit/inventory/meta/*.java .../components/*.java .../trim/*.java` → **EXIT=0**（仅 unchecked note）
- 批次2（inventory root 42 源文件）：同命令 `src/org/bukkit/inventory/*.java` → **EXIT=0**
  （首次因 T3-B 正在编辑 configuration 半成品而连带失败——sourcepath 闭包拉入其
  YamlConfiguration；以 dist/nexus-loader.jar 佐证编译通过后，14:56 复验全 sourcepath
  编译亦 **EXIT=0**，T3-B 已稳定）
- 层级验证（javap）：SkullMeta extends ItemMeta ✓、BookMeta$Spigot extends
  ItemMeta$Spigot ✓、PlayerInventory extends Inventory ✓、ItemStack.clone()→ItemStack ✓、
  static deserialize ✓、ItemMeta$__NexusPdc/Inventory$__NexusSlots 嵌套类存在 ✓
- 门禁工具：`python3 tools/ast_analyzer.py src/org/bukkit/inventory` →
  **68 files / 516 members / 六类发现全 0**（EMPTY_BODY/LITERAL_BODY/UOE/NOT_IMPL/
  MARKER/EMPTY_CTOR 均 0）

## 行为语义运行验证（纯 JVM，无游戏）
/home/z/t3e-probe/T3EProbe.java（54 断言，运行于 /tmp/t3e 编译产物 + dist/lib）：
**RESULT pass=54 fail=0**。覆盖：
1. 构造器落字段（type/amount/默认 amount=1）+ setAmount
2. setLore/getLore 往返 + 防御性拷贝 + hasLore + getItemMeta 引用同一性
3. addEnchant→getEnchants(Map)/getEnchantLevel/hasEnchant/removeEnchant
4. PDC set/get/has/getKeys/getOrDefault/remove 真实键值
5. ItemFlags Set 增删 + ItemStack.hasItemFlag
6. setCustomModelData→getCustomModelData/hasCustomModelData + getAsString 稳定字符串
7. meta.equals(clone) + isSimilar 忽略 amount + clone 独立对象 + equals/hashCode 一致
8. **SkullMeta instanceof ItemMeta + 经变体引用 setLore/getLore（继承链修复实证）**
9. BookMeta addPage/getPageCount/getPage/setTitle 返 true
10. addUnsafeEnchantment/getEnchantmentLevel/removeEnchantment 返旧等级 + toString 真实
11. Inventory 注册表：setItem/getItem/first/contains/firstEmpty/addItem 堆叠+空位/
    clear/size 派生
12. PlayerInventory：41 槽/armorContents 序/heldSlot/EquipmentSlot 映射
13. EntityEquipment：setItem(slot)/getChestplate/clear/掉落概率
14. ItemFactory.getItemMeta 产生实例 + spigot().setUnbreakable 落字段
15. serialize→static deserialize 往返

## 行为语义要点（供后续对照）
- getLore/getEnchants/getItemFlags/getCustomEffects 返回**不可变拷贝**（真实 Bukkit 契约）；
  getItemMeta 返回**同引用**（惰性创建后），setX 直接生效（比真实"副本"语义更宽容，向
  下兼容依赖副本语义的正确插件）
- addItem 剩余物 HashMap<原始索引,剩余栈>；移除按 isSimilar 数量扣减
- clone：新对象同字段值；meta 保持引用共享（浅拷贝），集合字段内容拷贝（防跨克隆串改）
- getAsString/serialize：LinkedHashMap 固定键序（display-name/lore/enchants/…），字符
  串表示稳定可比较

## 发现的问题 / 遗留
1. **ItemStack.of(Material) 保留实例形态**：真实 Paper API 疑为 static；生成面为实例
   方法。因无法确证语料调用形态且无 src 引用，按生成面保留（改 static 有断链风险），
   留给主代理按语料 invokestatic 证据定夺
2. Material 枚举仅 13 值——createMetaFor 启发式的大头收益（SKULL/POTION/BOOK 等子类
   cast）需 Material 扩充后才能完全兑现；现对 13 值与 null type 均安全回退 ItemMeta
3. T3-B 编辑 configuration 期间 sourcepath 闭包连带编译失败（已自愈）；后续并行编译
   验证需注意跨任务闭包干扰，建议主代理全量 build 作最终裁决
4. Bukkit.getItemFactory()/createInventory 等 facade 不在本人独占目录，ItemFactory
   实例化路径依赖 BehaviorProbe.instance()（无参构造器已具备）——若主代理后续把
   Bukkit.getItemFactory() 指向 new ItemFactory() 更稳
5. PersistentDataType 常量锚全 null（他目录）；__NexusPdc 按 raw type 存值不受影响，
   但 has(key,type) 无法按类型判别（与真实语义差异，行为级容忍）

## 下一步建议（主代理）
- 全量重生成时：extends/implements 修复应进 StubGenerator 生成面（meta 变体 extends
  ItemMeta、子 inventory extends Inventory、配方 implements Recipe）；本任务的 55 文件
  按 existsInSrc 实际内容判定应被保留
- Material 扩充后无需改本目录——createMetaFor 启发式自动命中新枚举名
- 双端重跑对照：预期修复家族中的 NoSuchMethodError（meta 变体上 ItemMeta 方法）与
  部分 ClassCastException（(Inventory)/(Recipe) cast）

## 阻塞点
无。全部任务完成：审查→深化→javac 双批次 0 错→ast 门禁 0 发现→54/54 运行断言通过。
