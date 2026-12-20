package com.linuxiso.model;

/**
 * Supported Linux distributions with their ISO listing base URLs.
 */
public enum Distro {

    CACHYOS(
            "CachyOS",
            "https://mirror.cachyos.org/ISO/desktop/"
    ),
    DEBIAN(
            "Debian",
            "https://cdimage.debian.org/debian-cd/current-live/amd64/iso-hybrid/"
    ),
    FEDORA(
            "Fedora",
            "https://download.fedoraproject.org/pub/fedora/linux/releases/"
    ),
    LINUX_MINT(
            "Linux Mint",
            "https://pub.linuxmint.io/stable/"
    ),
    UBUNTU(
            "Ubuntu Desktop LTS",
            "https://releases.ubuntu.com/"
    ),
    ZORIN_OS(
            "ZorinOS Core",
            "https://mirror.23m.com/zorinos/isos/"
    );

    private final String displayName;
    private final String baseUrl;

    Distro(String displayName, String baseUrl) {
        this.displayName = displayName;
        this.baseUrl = baseUrl;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
