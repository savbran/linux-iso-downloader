package com.linuxiso.service.impl;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LinuxMintServiceTest {

    @Test
    void latestFirst_sortsVersionDirsNumericallyNotByListingOrder() {
        // Listing order as served by ftp.fau.de: "22/" after "22.3/", "27/" last
        List<String> listing = List.of("19.3/", "21.3/", "22.1/", "22.2/", "22.3/", "22/", "27/", "27/");

        assertEquals(List.of("27/", "22.3/", "22.2/", "22.1/", "22/", "21.3/", "19.3/"),
                LinuxMintService.latestFirst(listing));
    }
}
