package com.jgeted.sagadyssey.worldsim.transfer;

import net.minecraft.world.Container;

import java.util.UUID;

public record TransferEndpoint(UUID id, Container container, int slots) {
    public TransferEndpoint(UUID id, Container container) {
        this(id, container, container.getContainerSize());
    }

    public TransferEndpoint {
        if (id == null || container == null || slots < 0 || slots > container.getContainerSize())
            throw new IllegalArgumentException("invalid endpoint");
    }
}
