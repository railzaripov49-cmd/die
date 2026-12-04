package com.sandevistan;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

public class SandevistanClient implements ClientModInitializer {
    private static KeyBinding activateKey;
    private static KeyBinding scanKey;
    private static KeyBinding igniteKey;
    private static boolean ctrlWasDown;
    private static boolean jumpWasDown;
    private static int airTicks;

    @Override
    public void onInitializeClient() {
        activateKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.sandevistan.activate",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_V,
                "key.category.sandevistan"));

        scanKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.sandevistan.scan",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_Z,
                "key.category.sandevistan"));

        igniteKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.sandevistan.script_ignite",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_R,
                "key.category.sandevistan"));
        ScanMode.setIgniteKey(igniteKey);

        ClientPlayNetworking.registerGlobalReceiver(StatePayload.ID,
                (payload, context) -> ClientState.apply(payload));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (activateKey.wasPressed()) {
                if (client.player != null) {
                    ClientPlayNetworking.send(new ActivatePayload());
                }
            }
            // Рывок на Ctrl. Читаем клавишу напрямую, чтобы не ломать бег (он тоже на Ctrl).
            boolean ctrl = InputUtil.isKeyPressed(client.getWindow().getHandle(), GLFW.GLFW_KEY_LEFT_CONTROL);
            if (ctrl && !ctrlWasDown && client.player != null && client.currentScreen == null
                    && ClientState.LOCAL.active) {
                ClientPlayNetworking.send(new DashPayload(
                        client.player.input.movementForward,
                        client.player.input.movementSideways));
            }
            ctrlWasDown = ctrl;

            // Второй прыжок: новое нажатие пробела в воздухе, пока имплант включён.
            boolean jump = client.options.jumpKey.isPressed();
            if (client.player != null) {
                if (client.player.isOnGround()) airTicks = 0; else airTicks++;
                if (jump && !jumpWasDown && client.currentScreen == null && ClientState.LOCAL.active
                        && airTicks >= 3
                        && !client.player.isTouchingWater() && !client.player.isClimbing()
                        && !client.player.hasVehicle() && !client.player.isFallFlying()
                        && !client.player.getAbilities().flying) {
                    ClientPlayNetworking.send(new DoubleJumpPayload());
                }
            }
            jumpWasDown = jump;

            // Режим сканирования на Z: без энергии, независимо от импланта.
            while (scanKey.wasPressed()) {
                if (client.player != null && client.currentScreen == null) {
                    ScanMode.toggle(client);
                }
            }
            // Скрипт «Поджог»: работает только в режиме сканирования, по цели под прицелом.
            while (igniteKey.wasPressed()) {
                if (client.player != null && client.currentScreen == null) {
                    ScanMode.tryIgnite(client);
                }
            }
            ScanMode.tick(client);
            BlockBreakTracker.tick(client);

            ClientState.tick(client);
        });

        HudRenderCallback.EVENT.register((drawContext, tickCounter) -> {
            ScanOverlay.render(drawContext, tickCounter.getTickDelta(false));
            HudOverlay.render(drawContext);
        });
        WorldRenderEvents.AFTER_ENTITIES.register(GhostRenderer::render);
    }
}
