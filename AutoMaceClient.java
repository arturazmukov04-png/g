package com.example.automace;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.AxeItem;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.EntityHitResult;
import org.lwjgl.glfw.GLFW;

public class AutoMaceClient implements ClientModInitializer {
    /** Если удар не прошёл, повторить можно не раньше чем через столько тиков. */
    private static final int RETRY_TICKS = 10;

    private AutoMaceConfig config;
    private KeyBinding toggleKey;
    private KeyBinding stunSlamKey;

    private int cooldown = 0;
    private int restoreTimer = 0;
    private int previousSlot = -1;
    /** Слот, который мод выбрал последним. */
    private int modSlot = -1;
    /** Цель, которую на следующем тике нужно добить булавой. */
    private LivingEntity pendingTarget;

    @Override
    public void onInitializeClient() {
        config = AutoMaceConfig.load();

        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("automace", "main"));
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.automace.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, category));
        stunSlamKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.automace.stunslam", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, category));

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.interactionManager == null) {
            previousSlot = -1;
            pendingTarget = null;
            cooldown = 0;
            return;
        }

        while (toggleKey.wasPressed()) {
            config.enabled = !config.enabled;
            config.save();
            notify(player, config.enabled ? "automace.on" : "automace.off", config.enabled);
        }
        while (stunSlamKey.wasPressed()) {
            config.stunSlam = !config.stunSlam;
            config.save();
            notify(player, config.stunSlam ? "automace.stunslam.on" : "automace.stunslam.off", config.stunSlam);
        }

        // Второй удар Stun Slam: ровно на следующий тик после топора
        if (pendingTarget != null) {
            finishStunSlam(client, player);
            return;
        }

        tickRestore(player);

        if (cooldown > 0) cooldown--;
        // Новое падение — новая попытка
        if (player.isOnGround()) cooldown = 0;

        if (!config.enabled || cooldown > 0 || client.currentScreen != null) return;
        if (!isFalling(player)) return;

        // crosshairTarget уже учитывает блоки между игроком и целью
        if (!(client.crosshairTarget instanceof EntityHitResult hit)) return;
        if (!(hit.getEntity() instanceof LivingEntity target)) return;
        if (!isValidTarget(player, target)) return;

        double range = player.getEntityInteractionRange();
        if (player.getEyePos().squaredDistanceTo(hit.getPos()) > range * range) return;

        PlayerInventory inventory = player.getInventory();
        int mace = findMace(inventory);
        if (mace == -1) return;

        if (target.isBlocking()) {
            // Без топора или с выключенным Stun Slam не тратим удар булавы на щит
            if (!config.stunSlam) return;
            int axe = findAxe(inventory);
            if (axe == -1) return;

            attack(client, player, target, axe);
            pendingTarget = target;
        } else {
            attack(client, player, target, mace);
        }
    }

    private void finishStunSlam(MinecraftClient client, ClientPlayerEntity player) {
        LivingEntity target = pendingTarget;
        pendingTarget = null;

        PlayerInventory inventory = player.getInventory();
        int mace = findMace(inventory);
        boolean stillOnTarget = client.crosshairTarget instanceof EntityHitResult hit
                && hit.getEntity() == target;

        if (config.enabled && config.stunSlam && client.currentScreen == null
                && mace != -1 && target.isAlive() && stillOnTarget
                && inventory.getSelectedSlot() == modSlot) {
            attack(client, player, target, mace);
        } else {
            // Комбо сорвалось: вернём слот на следующем тике
            restoreTimer = 1;
        }
    }

    private void notify(ClientPlayerEntity player, String key, boolean on) {
        player.sendMessage(Text.translatable(key)
                .formatted(on ? Formatting.GREEN : Formatting.RED), false);
    }

    private boolean isFalling(ClientPlayerEntity player) {
        return !player.isOnGround()
                && player.getVelocity().y < 0
                && player.fallDistance > config.minFallDistance
                && !player.isGliding()
                && !player.isTouchingWater()
                && !player.isInLava()
                && !player.isClimbing()
                && !player.hasVehicle()
                && !player.getAbilities().flying
                && !player.isSpectator()
                && !player.isUsingItem();
    }

    private boolean isValidTarget(ClientPlayerEntity player, LivingEntity target) {
        if (!target.isAlive() || target instanceof ArmorStandEntity) return false;
        if (player.isTeammate(target)) return false;
        if (target instanceof PlayerEntity other) return !other.isCreative() && !other.isSpectator();
        return !config.onlyPlayers;
    }

    private int findMace(PlayerInventory inventory) {
        for (int i = 0; i < 9; i++) {
            if (inventory.getStack(i).isOf(Items.MACE)) return i;
        }
        return -1;
    }

    private int findAxe(PlayerInventory inventory) {
        for (int i = 0; i < 9; i++) {
            if (inventory.getStack(i).getItem() instanceof AxeItem) return i;
        }
        return -1;
    }

    private void attack(MinecraftClient client, ClientPlayerEntity player, LivingEntity target, int slot) {
        PlayerInventory inventory = player.getInventory();
        int current = inventory.getSelectedSlot();

        if (current != slot) {
            // Не затираем исходный слот, если прошлый возврат ещё не выполнен
            if (previousSlot == -1) previousSlot = current;
            inventory.setSelectedSlot(slot);
        }
        modSlot = slot;

        // attackEntity сам отправит серверу новый слот перед пакетом атаки
        client.interactionManager.attackEntity(player, target);
        player.swingHand(Hand.MAIN_HAND);

        cooldown = RETRY_TICKS;
        restoreTimer = Math.max(1, config.restoreDelayTicks);
    }

    private void tickRestore(ClientPlayerEntity player) {
        if (previousSlot == -1 || --restoreTimer > 0) return;

        PlayerInventory inventory = player.getInventory();
        // Если игрок сам переключил слот, не мешаем ему
        if (config.restoreSlot && inventory.getSelectedSlot() == modSlot) {
            inventory.setSelectedSlot(previousSlot);
        }
        previousSlot = -1;
    }
}
