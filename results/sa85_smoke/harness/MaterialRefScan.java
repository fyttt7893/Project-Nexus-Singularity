import java.io.DataInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** SA-8.5: constant-pool audit of every org/bukkit/Material member referenced by EssentialsX. */
public class MaterialRefScan {
    public static void main(String[] args) throws Exception {
        Path jar = Path.of(args.length > 0 ? args[0]
                : "/home/z/my-project/nexus-main/data/component_pool/EssentialsX-2.20.1.jar");
        TreeMap<String, Set<String>> methods = new TreeMap<>();
        TreeMap<String, Set<String>> fields = new TreeMap<>();
        int classes = 0;
        try (JarFile jf = new JarFile(jar.toFile())) {
            for (Enumeration<JarEntry> e = jf.entries(); e.hasMoreElements(); ) {
                JarEntry je = e.nextElement();
                if (!je.getName().endsWith(".class")) continue;
                String owner = je.getName().replace('/', '.').replace(".class", "");
                try (InputStream in = jf.getInputStream(je)) {
                    try {
                        scan(in, owner, methods, fields);
                    } catch (RuntimeException ex) {
                        System.out.println("!! scan failed on " + owner + ": " + ex);
                        throw ex;
                    }
                    classes++;
                }
            }
        }
        System.out.println("== scanned classes: " + classes);
        System.out.println("== METHODS of org/bukkit/Material referenced (" + methods.size() + ")");
        methods.forEach((d, cs) -> System.out.println("M " + d + "  <- " + cs));
        System.out.println("== FIELDS of org/bukkit/Material referenced (" + fields.size() + ")");
        fields.forEach((d, cs) -> System.out.println("F " + d + "  <- " + cs));
    }

    static void scan(InputStream in, String owner, TreeMap<String, Set<String>> methods,
            TreeMap<String, Set<String>> fields) throws Exception {
        DataInputStream d = new DataInputStream(in);
        if (d.readInt() != 0xCAFEBABE) throw new IllegalStateException("bad class");
        d.readUnsignedShort(); d.readUnsignedShort();
        int count = d.readUnsignedShort();
        String[] utf8 = new String[count];
        int[] clsIdx = new int[count];
        int[] natName = new int[count];
        int[] natDesc = new int[count];
        int[] refClass = new int[count];
        int[] refNat = new int[count];
        int[] tag = new int[count];
        for (int i = 1; i < count; i++) {
            int t = d.readUnsignedByte();
            tag[i] = t;
            switch (t) {
                case 1: utf8[i] = d.readUTF(); break;
                case 3: d.readInt(); break;
                case 4: d.readFloat(); break;
                case 5: case 6: d.readLong(); i++; break;
                case 7: clsIdx[i] = d.readUnsignedShort(); break;
                case 8: d.readUnsignedShort(); break;
                case 9: case 10: case 11:
                    refClass[i] = d.readUnsignedShort();
                    refNat[i] = d.readUnsignedShort();
                    break;
                case 12:
                    natName[i] = d.readUnsignedShort();
                    natDesc[i] = d.readUnsignedShort();
                    break;
                case 15: d.readUnsignedByte(); d.readUnsignedShort(); break;
                case 16: case 19: case 20: d.readUnsignedShort(); break;
                case 17: case 18: d.readUnsignedShort(); d.readUnsignedShort(); break;
                default: throw new IllegalStateException("tag " + t + " at " + i);
            }
        }
        for (int i = 1; i < count; i++) {
            int t = tag[i];
            if (t != 9 && t != 10 && t != 11) continue;
            String c = utf8[clsIdx[refClass[i]]];
            if (!"org/bukkit/Material".equals(c)) continue;
            int nat = refNat[i];
            String desc = utf8[natName[nat]] + ":" + utf8[natDesc[nat]];
            (t == 9 ? fields : methods).computeIfAbsent(desc, k -> new java.util.TreeSet<>()).add(owner);
        }
    }
}
