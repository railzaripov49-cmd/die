package com.sandevistan;

import net.minecraft.block.Block;
import net.minecraft.registry.Registries;

/** Редкость блока по цвету надписи: белый, зелёный, синий, фиолетовый, оранжевый. */
public final class BlockRarity {
    public static final int COMMON = 0xFFFFFF;
    public static final int UNCOMMON = 0x4DFF6A;
    public static final int RARE = 0x4DA6FF;
    public static final int EPIC = 0xB45CFF;
    public static final int LEGENDARY = 0xFFAA00;

    private static final String[] LEGENDARY_KEYS = {
            "ancient_debris", "netherite", "beacon", "dragon_egg", "end_portal_frame",
            "reinforced_deepslate", "spawner", "vault", "conduit"};
    private static final String[] EPIC_KEYS = {
            "diamond", "emerald", "enchanting_table", "obsidian", "respawn_anchor",
            "ender_chest", "budding_amethyst"};
    private static final String[] RARE_KEYS = {
            "gold_ore", "gold_block", "raw_gold", "gilded", "lapis", "redstone_ore",
            "redstone_block", "nether_quartz_ore"};
    private static final String[] UNCOMMON_KEYS = {
            "coal_ore", "iron_ore", "copper_ore", "raw_iron", "raw_copper",
            "iron_block", "copper_block", "coal_block"};

    private BlockRarity() {}

    public static int colorOf(Block block) {
        String id = Registries.BLOCK.getId(block).getPath();
        if (matches(id, LEGENDARY_KEYS)) return LEGENDARY;
        if (matches(id, EPIC_KEYS)) return EPIC;
        if (matches(id, RARE_KEYS)) return RARE;
        if (matches(id, UNCOMMON_KEYS)) return UNCOMMON;
        return COMMON;
    }

    private static boolean matches(String id, String[] keys) {
        for (String k : keys) {
            if (id.contains(k)) return true;
        }
        return false;
    }
}
