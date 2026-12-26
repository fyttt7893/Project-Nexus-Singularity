package org.bukkit.configuration.file;

/** FileConfigurationOptions（热修复 #11：Chunky BukkitConfig 真实调用 options().copyDefaults）。 */
public class FileConfigurationOptions {

    private final FileConfiguration configuration;
    private boolean copyDefaults;
    private char pathSeparator = '.';
    private String header;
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

    public FileConfigurationOptions header(String value) {
        this.header = value;
        return this;
    }

    public String header() {
        return header;
    }

    public FileConfigurationOptions copyHeader(boolean value) {
        this.copyHeader = value;
        return this;
    }

    public boolean copyHeader() {
        return copyHeader;
    }
}
