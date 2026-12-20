package com.linuxiso.service.impl;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FedoraServiceTest {

    @Test
    void latestFirst_sortsReleaseDirsNumericallyNotLexically() {
        // dl.fedoraproject.org lists "7/", "8/", "9/" after "45/"
        List<String> listing = List.of("10/", "44/", "45/", "7/", "9/");

        assertEquals(List.of("45/", "44/", "10/", "9/", "7/"), FedoraService.latestFirst(listing));
    }
}
