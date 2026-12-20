package com.linuxiso.service;

import com.linuxiso.model.IsoFile;
import com.linuxiso.model.Checksum;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Contract for fetching available ISO files from a Linux distribution mirror.
 * Each supported distro has its own implementation under service/impl/.
 */
public interface DistroService {

    /**
     * Fetches the list of available ISOs from the distro's mirror.
     *
     * @return ordered list of available ISO files (newest first)
     * @throws IOException if the mirror is unreachable or the response cannot be parsed
     */
    List<IsoFile> fetchAvailableIsos() throws IOException;

    /**
     * Fetches the expected checksum after an ISO has been downloaded.
     *
     * @return the checksum when the mirror provides one, otherwise empty
     */
    default Optional<Checksum> fetchChecksum(IsoFile iso) throws IOException {
        return Optional.empty();
    }
}
