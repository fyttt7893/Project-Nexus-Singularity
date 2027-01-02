import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SA-8.5: derive modern material name -> legacy base id from WorldEdit's bundled
 * legacy.json (authoritative pre-flattening data-value table).
 *
 * Resolution: block id wins over item id; among block ids prefer one with a data==0
 * entry (smallest such), else the largest; explicit overrides for technical states
 * (double slabs, lit redstone torch, dead bush).
 */
public class LegacyExtract {
    public static void main(String[] args) throws Exception {
        String json = Files.readString(Path.of(
                "/tmp/sa8_5_legacy/com/sk89q/worldedit/world/registry/legacy.json"));
        Pattern p = Pattern.compile("\"(\\d+):(\\d+)\":\"minecraft:([a-z0-9_]+)(?:\\[[^\"]*\\])?\"");
        Matcher m = p.matcher(json);
        boolean inBlocks = json.indexOf("\"blocks\"") < json.indexOf("\"items\"");
        // section-aware second pass: split at "items":
        int itemsAt = json.indexOf("\"items\"");
        TreeMap<String, TreeSet<Integer>> blockIds = new TreeMap<>();
        TreeMap<String, TreeSet<Integer>> itemIds = new TreeMap<>();
        Map<String, TreeSet<Integer>> dataZero = new HashMap<>(); // name -> ids having data==0 (blocks)
        Matcher m2 = p.matcher(json);
        while (m2.find()) {
            int id = Integer.parseInt(m2.group(1));
            int data = Integer.parseInt(m2.group(2));
            String name = m2.group(3);
            boolean block = m2.start() < itemsAt;
            (block ? blockIds : itemIds).computeIfAbsent(name, k -> new TreeSet<>()).add(id);
            if (block && data == 0) {
                dataZero.computeIfAbsent(name, k -> new TreeSet<>()).add(id);
            }
        }
        // merge: name -> chosen id
        TreeMap<String, Integer> chosen = new TreeMap<>();
        for (String name : blockIds.keySet()) {
            TreeSet<Integer> ids = blockIds.get(name);
            TreeSet<Integer> dz = dataZero.get(name);
            int pick;
            if (dz != null && !dz.isEmpty()) {
                pick = dz.first();
            } else {
                pick = ids.last();
            }
            chosen.put(name, pick);
        }
        for (String name : itemIds.keySet()) {
            if (!chosen.containsKey(name)) {
                chosen.put(name, itemIds.get(name).first());
            }
        }
        // overrides (technical-state disambiguation, vanilla semantics)
        Map<String, Integer> over = new HashMap<>();
        for (String s : new String[]{"STONE_SLAB", "SANDSTONE_SLAB", "COBBLESTONE_SLAB", "BRICK_SLAB",
                "STONE_BRICK_SLAB", "NETHER_BRICK_SLAB", "QUARTZ_SLAB", "PETRIFIED_OAK_SLAB"}) {
            over.put(s, 44);
        }
        for (String s : new String[]{"OAK_SLAB", "SPRUCE_SLAB", "BIRCH_SLAB", "JUNGLE_SLAB",
                "ACACIA_SLAB", "DARK_OAK_SLAB"}) {
            over.put(s, 126);
        }
        over.put("RED_SANDSTONE_SLAB", 182);
        over.put("PURPUR_SLAB", 205);
        over.put("DEAD_BUSH", 32);        // 31:0 in WorldEdit's table maps to dead_bush, but vanilla 31 = grass
        over.put("REDSTONE_TORCH", 76);   // lit torch is the surviving modern block
        over.put("REDSTONE_WALL_TORCH", 76);
        over.put("FURNACE", 61);          // unlit base state (json only carries facing variants 61:2+)
        over.put("PUMPKIN", 86);          // uncarved pumpkin block (json only lists carved_pumpkin)
        over.put("RED_BED", 355);         // WorldEdit maps block 26:* to red_bed arbitrarily; keep all 16 beds on the item id
        // json (1.13-era) name -> our 1.21-era enum constant renames
        Map<String, String> renames = new HashMap<>();
        renames.put("grass", "SHORT_GRASS");
        renames.put("sign", "OAK_SIGN");
        renames.put("wall_sign", "OAK_WALL_SIGN");
        renames.put("grass_path", "DIRT_PATH");
        renames.put("snow_layer", "SNOW");
        renames.put("melon_block", "MELON");
        renames.put("waterlily", "LILY_PAD"); // json may use either
        renames.put("water_lily", "LILY_PAD");
        renames.put("lily_pad", "LILY_PAD");
        renames.put("netherbrick", "NETHER_BRICKS");
        renames.put("red_nether_brick", "RED_NETHER_BRICKS");
        renames.put("nether_wart_block", "NETHER_WART_BLOCK");
        renames.put("magma", "MAGMA_BLOCK");
        renames.put("end_bricks", "END_STONE_BRICKS");
        renames.put("end_stone_bricks", "END_STONE_BRICKS");
        renames.put("bone_block", "BONE_BLOCK");
        renames.put("observer", "OBSERVER");
        renames.put("structure_void", "STRUCTURE_VOID");
        renames.put("chorus_plant", "CHORUS_PLANT");
        renames.put("chorus_flower", "CHORUS_FLOWER");
        renames.put("purpur_double_slab", "PURPUR_DOUBLE_SLAB"); // not in enum; ignored below
        renames.put("double_plant", "SUNFLOWER"); // handled per-name below

        List<String> mats = Files.readAllLines(Path.of("/tmp/sa8_5_mats.txt"));
        TreeSet<String> have = new TreeSet<>(mats);
        StringBuilder sb = new StringBuilder();
        TreeMap<String, Integer> finalMap = new TreeMap<>();
        for (Map.Entry<String, Integer> e : chosen.entrySet()) {
            String base = e.getKey();
            String enumName = renames.getOrDefault(base, base).toUpperCase(Locale.ROOT);
            if (over.containsKey(enumName)) {
                finalMap.put(enumName, over.get(enumName));
                continue;
            }
            if (!have.contains(enumName)) {
                continue;
            }
            finalMap.put(enumName, e.getValue());
        }
        // double_plant family: sunflower/lilac/rose_bush/peony/tall_grass/large_fern all legacy 175
        for (String s : new String[]{"SUNFLOWER", "LILAC", "ROSE_BUSH", "PEONY", "TALL_GRASS", "LARGE_FERN"}) {
            if (have.contains(s)) {
                finalMap.put(s, 175);
            }
        }
        // 1.14 dye renames: legacy 351 with data, modern names not present in the 1.13-era json
        for (String s : new String[]{"BLACK_DYE", "RED_DYE", "GREEN_DYE", "BROWN_DYE", "BLUE_DYE",
                "WHITE_DYE", "YELLOW_DYE"}) {
            if (have.contains(s) && !finalMap.containsKey(s)) {
                finalMap.put(s, 351);
            }
        }
        // overrides apply to enum-present names even when absent from the json (e.g. PUMPKIN)
        for (Map.Entry<String, Integer> e : over.entrySet()) {
            if (have.contains(e.getKey())) {
                finalMap.put(e.getKey(), e.getValue());
            }
        }
        for (Map.Entry<String, Integer> e : finalMap.entrySet()) {
            sb.append("            \"").append(e.getKey()).append("=").append(e.getValue()).append("\",\n");
        }
        Files.writeString(Path.of("/tmp/sa8_5_legacy/table.txt"), sb.toString());
        System.out.println("final table entries: " + finalMap.size());
        // eyeball: json names (blocks) unmatched in enum
        System.out.println("== block names in json NOT matching any enum constant (eyeball for renames):");
        for (String n : blockIds.keySet()) {
            String en = renames.getOrDefault(n, n).toUpperCase(Locale.ROOT);
            if (!have.contains(en) && !finalMap.containsKey(en)) {
                System.out.println("   " + n);
            }
        }
    }
}
