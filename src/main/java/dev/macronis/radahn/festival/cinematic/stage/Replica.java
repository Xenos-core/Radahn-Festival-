package dev.macronis.radahn.festival.cinematic.stage;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.EnumMap;
import java.util.Map;

/**
 * A copy of a player taken while we still own them, so the body can be shown
 * after they're dead, gone or somewhere else.
 */
public record Replica(String name, PlayerProfile profile, Map<EquipmentSlot, ItemStack> gear) {

    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND};

    /** Player thread. */
    public static Replica of(Player p) {
        Map<EquipmentSlot, ItemStack> gear = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : SLOTS) {
            ItemStack item = p.getInventory().getItem(slot);
            if (item != null && !item.getType().isAir()) gear.put(slot, item.clone());
        }
        return new Replica(p.getName(), p.getPlayerProfile(), gear);
    }

    /** A still Mannequin with their skin and gear, staring up at {@code pitch} degrees. Stage thread. */
    public Mannequin spawn(Stage stage, Location at, float pitch) {
        return stage.spawn(at, Mannequin.class, m -> {
            m.setProfile(ResolvableProfile.resolvableProfile(profile));
            m.setDescription(null);
            m.setInvulnerable(true);
            m.setImmovable(true);
            m.setGravity(false);
            m.setSilent(true);
            m.setCollidable(false);
            m.setAI(false);
            m.customName(Component.text(name));
            m.setCustomNameVisible(false);
            m.setRotation(at.getYaw(), -pitch);
            gear.forEach((slot, item) -> m.getEquipment().setItem(slot, item.clone()));
        });
    }
}
