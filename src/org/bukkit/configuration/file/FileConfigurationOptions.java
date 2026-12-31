package org.bukkit.configuration.file;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * FileConfigurationOptions（真实 Bukkit 签名面 + 行为级状态）。
 *
 * 语料证据：Slimefun dough Config / bstats Metrics / Chunky BukkitConfig 调用面：
 *   header(String)FileConfigurationOptions ×5、copyDefaults(Z) ×5、copyHeader(Z) ×5、
 *   copyHeader()Z ×1、setHeader(List)FileConfigurationOptions ×1（本任务补齐，K12）。
 */
public class FileConfigurationOptions {

    private final FileConfiguration configuration;
    private boolean copyDefaults;
    private char pathSeparator = '.';
    /** header 双形态：单串（header(String)）与行列表（setHeader(List)）；序列化统一按行走 "# "。 */
    private List<String> header = new ArrayList<>();
    private boolean copyHeader = true;

    protected FileConfigurationOptions(FileConfiguration configuration) {
        this.configuration = configuration;
    }

    public FileConfiguration configuration() {
        return configuration;
    }

    public FileConfigurationOptions copyDefaults(boolean value) {
        this.copyDefaults = value;
        return this;
    }

    public boolean copyDefaults() {
        return copyDefaults;
    }

    public FileConfigurationOptions pathSeparator(char value) {
        this.pathSeparator = value;
        return this;
    }

    public char pathSeparator() {
        return pathSeparator;
    }

    /** 单串 header（多行按 \n 拆行存储）。 */
    public FileConfigurationOptions header(String value) {
        this.header = value == null ? new ArrayList<>()
                : new ArrayList<>(Arrays.asList(value.split("\n")));
        return this;
    }

    /** header 取值（单串形态；多行以 \n 连接）。 */
    public String header() {
        return String.join("\n", header);
    }

    /** 行列表 header（Chunky BukkitConfig 描述符）。 */
    public FileConfigurationOptions setHeader(List<String> value) {
        this.header = value == null ? new ArrayList<>() : new ArrayList<>(value);
        return this;
    }

    /** header 取值（行列表形态）。 */
    public List<String> getHeader() {
        return new ArrayList<>(header);
    }

    public FileConfigurationOptions copyHeader(boolean value) {
        this.copyHeader = value;
        return this;
    }

    public boolean copyHeader() {
        return copyHeader;
    }
}
