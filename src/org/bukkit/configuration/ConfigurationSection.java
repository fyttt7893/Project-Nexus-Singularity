package org.bukkit.configuration;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.bukkit.inventory.ItemStack;

/**
 * 配置节（真实 Bukkit 签名面）。
 *
 * 签名来源：语料字节码引用面全量提取（T3-B，2026-12-31）——
 * invokeinterface 直接证据：set(String,Object)V ×126、getString ×76、getBoolean(String)Z ×46、
 * getConfigurationSection ×43、isSet ×35、getInt ×35、getKeys(Z)Set ×17、createSection ×15、
 * getStringList ×14、getDouble(String;D)D ×13、getInt(String;I)I ×9、get(String)Object ×4、
 * isList ×3、contains(String)Z ×3、isItemStack/getValues(Z)Map/getCurrentPath/getLong(String)J/
 * isString/getItemStack(String;ItemStack)ItemStack 各 1。
 * set 恒为 void（真实 Bukkit；此前 Object 返回值与 152+ 预编译调用点描述符不匹配）。
 */
public interface ConfigurationSection {

    // ---------- 键集 / 值集（递归收集） ----------

    /** deep=true → "a.b.c" 全路径（递归）；false → 仅直接子键。 */
    Set<String> getKeys(boolean deep);

    /** deep=true → 全路径→值（子节为 MemorySection 实例）；false → 直接子键→值。 */
    Map<String, Object> getValues(boolean deep);

    // ---------- 存在性 ----------

    /** 值存在（含 defaults 层回退）。 */
    boolean contains(String path);

    /** 仅本层有值（不查 defaults；bstats isSet("serverUuid") 语义）。 */
    boolean isSet(String path);

    // ---------- 读：原始 ----------

    Object get(String path);

    Object get(String path, Object def);

    // ---------- 读：类型化（真实 Object→目标转换） ----------

    String getString(String path);

    String getString(String path, String def);

    boolean isString(String path);

    int getInt(String path);

    int getInt(String path, int def);

    boolean getBoolean(String path);

    boolean getBoolean(String path, boolean def);

    double getDouble(String path);

    double getDouble(String path, double def);

    long getLong(String path);

    long getLong(String path, long def);

    List<?> getList(String path);

    List<?> getList(String path, List<?> def);

    boolean isList(String path);

    List<String> getStringList(String path);

    List<Integer> getIntegerList(String path);

    // ---------- 读：类型化列表族（R2-7，真实 Bukkit ConfigurationSection 全签名） ----------

    /** List&lt;Byte&gt;：Number→byteValue / String 解析，失败项跳过；非 List 单值可转则单元素列表。 */
    List<Byte> getByteList(String path);

    /** List&lt;Short&gt;：同上转换族。 */
    List<Short> getShortList(String path);

    /** List&lt;Long&gt;：同上转换族。 */
    List<Long> getLongList(String path);

    /** List&lt;Float&gt;：同上转换族。 */
    List<Float> getFloatList(String path);

    /** List&lt;Double&gt;：同上转换族。 */
    List<Double> getDoubleList(String path);

    /** List&lt;Character&gt;：Character 直取 / 单字符 String 直取，其余跳过。 */
    List<Character> getCharacterList(String path);

    /** List&lt;Boolean&gt;：Boolean 直取 / String 按词法解析，其余跳过。 */
    List<Boolean> getBooleanList(String path);

    /** List&lt;Map&lt;?,?&gt;&gt;：仅保留 Map 项（真实 Bukkit getMapList 语义）。 */
    List<Map<?, ?>> getMapList(String path);

    // ---------- 读：ItemStack（XItemStack / Slimefun Config 调用面） ----------

    ItemStack getItemStack(String path);

    ItemStack getItemStack(String path, ItemStack def);

    boolean isItemStack(String path);

    // ---------- 读：子节 ----------

    ConfigurationSection getConfigurationSection(String path);

    boolean isConfigurationSection(String path);

    // ---------- 写 ----------

    /** void（真实 Bukkit 签名；点分路径建嵌套节；value=null 移除键）。 */
    void set(String path, Object value);

    /** 新建（或取已存在的）子节：返回可继续 set 的节，父子/root 关联一致。 */
    ConfigurationSection createSection(String path);

    /** 新建子节并以 map 填充（真实 Bukkit 重载）。 */
    ConfigurationSection createSection(String path, Map<?, ?> map);

    // ---------- 结构元信息 ----------

    String getCurrentPath();

    String getName();

    Configuration getRoot();

    ConfigurationSection getParent();

    ConfigurationSection getDefaultSection();
}
