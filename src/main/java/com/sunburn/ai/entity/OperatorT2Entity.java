package com.sunburn.ai.entity;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.world.World;

public class OperatorT2Entity extends OperatorEntity {
    public OperatorT2Entity(EntityType<? extends HostileEntity> type, World world) {
        super(type, world, 2);
    }
}
