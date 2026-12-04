package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The two ways out of the arena that aren't winning: a great sword from the sky,
 * or chains dragging you into the ground for running away.
 */
public final class Deaths {

    private static final BlockData BLOOD = Material.REDSTONE_BLOCK.createBlockData();
    private static final int FALL = 10;

    private final RadahnFestival plugin;

    public Deaths(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    /** The sword falls into the body, blood, then soul fire rising. Run on the body's region. */
    public void sword(Location body) {
        Location at = body.clone();
        at.setYaw(0);
        at.setPitch(0);
        World w = at.getWorld();

        ItemDisplay sword = w.spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.NETHERITE_SWORD));
            d.setPersistent(false);
            d.setTransformationMatrix(swordAt(14f));
        });
        w.playSound(at, Sound.ITEM_TRIDENT_THUNDER, 1.2f, 0.7f);

        plugin.tasks().entityLater(sword, 2, () -> {
            sword.setInterpolationDelay(0);
            sword.setInterpolationDuration(FALL);
            sword.setTransformationMatrix(swordAt(1.2f));
        });

        plugin.tasks().entityLater(sword, FALL + 2, () -> {
            Location hit = at.clone().add(0, 0.6, 0);
            w.playSound(hit, Sound.ITEM_TRIDENT_HIT_GROUND, 1.5f, 0.5f);
            w.playSound(hit, Sound.ENTITY_PLAYER_HURT_SWEET_BERRY_BUSH, 1.2f, 0.6f);
            w.spawnParticle(Particle.BLOCK, hit, 60, 0.4, 0.3, 0.4, 0.2, BLOOD);
            w.spawnParticle(Particle.DUST, hit, 40, 0.7, 0.2, 0.7, 0, Chains.RED);

            // bleeding in hell
            int[] t = {0};
            plugin.tasks().entityTimer(sword, 1, 3, task -> {
                w.spawnParticle(Particle.SOUL_FIRE_FLAME, at, 6, 0.6, 0.1, 0.6, 0.03);
                w.spawnParticle(Particle.DRIPPING_LAVA, at.clone().add(0, 1.4, 0), 2, 0.2, 0.3, 0.2, 0);
                if (t[0] % 4 == 0) w.spawnParticle(Particle.DUST, at, 6, 0.5, 0.05, 0.5, 0, Chains.RED);
                if ((t[0] += 3) >= 60) {
                    task.cancel();
                    sword.remove();
                }
            });
        });
    }

    /** Point down, big, {@code height} blocks above the body. */
    private static Matrix4f swordAt(float height) {
        return new Matrix4f()
                .translate(0, height, 0)
                .rotate(new Quaternionf().rotationZ((float) Math.toRadians(135)))
                .scale(2.6f);
    }

    /**
     * Chains burst out of the ground, grab a copy of the player and drag it under.
     * Player thread, call it before their gear drops so the copy still wears it.
     */
    public void rip(Player p) {
        Location at = p.getLocation();
        at.setPitch(0);
        World w = at.getWorld();

        Mannequin body = w.spawn(at, Mannequin.class, m -> {
            m.setProfile(ResolvableProfile.resolvableProfile(p.getPlayerProfile()));
            m.setPersistent(false);
            m.setInvulnerable(true);
            m.setImmovable(true);
            m.setGravity(false);
            m.customName(p.name());
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                ItemStack item = p.getInventory().getItem(slot);
                if (item != null) m.getEquipment().setItem(slot, item.clone());
            }
        });

        Location flat = at.clone();
        flat.setYaw(0);
        List<BlockDisplay> links = new ArrayList<>();
        Vector3f waist = new Vector3f(0, 1.1f, 0);
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2 + Math.PI / 4;
            Vector3f anchor = new Vector3f((float) Math.cos(a) * 1.4f, -0.3f, (float) Math.sin(a) * 1.4f);
            Vector3f dir = new Vector3f(waist).sub(anchor);
            float len = dir.length();
            Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir.normalize());
            links.add(w.spawn(flat, BlockDisplay.class, d -> {
                d.setBlock(Material.IRON_CHAIN.createBlockData());
                d.setPersistent(false);
                d.setTransformationMatrix(Chains.matrix(anchor, rot, len));
            }));
        }

        BlockData ground = at.clone().subtract(0, 1, 0).getBlock().getBlockData();
        w.playSound(at, Sound.BLOCK_CHAIN_FALL, 1.5f, 0.5f);
        w.playSound(at, Sound.ENTITY_WARDEN_EMERGE, 1f, 1.3f);
        w.spawnParticle(Particle.BLOCK, at, 40, 0.8, 0.1, 0.8, 0.1, ground);

        int[] t = {0};
        plugin.tasks().entityTimer(body, 8, 1, task -> {
            t[0]++;
            Location down = body.getLocation().subtract(0, 0.13, 0);
            body.teleportAsync(down);
            w.spawnParticle(Particle.BLOCK, at, 6, 0.4, 0.05, 0.4, 0.05, ground);
            w.spawnParticle(Particle.SOUL, at, 1, 0.3, 0.1, 0.3, 0.02);
            if (t[0] == 1) {
                for (BlockDisplay d : links) {
                    plugin.tasks().entity(d, () -> {
                        d.setInterpolationDelay(0);
                        d.setInterpolationDuration(16);
                        d.setTransformationMatrix(new Matrix4f().translate(0, -2.2f, 0).mul(toMatrix(d)));
                    });
                }
            }
            if (t[0] >= 18) {
                task.cancel();
                w.playSound(at, Sound.ENTITY_WARDEN_DIG, 1f, 0.8f);
                body.remove();
                for (BlockDisplay d : links) plugin.tasks().entity(d, d::remove);
            }
        });
    }

    private static Matrix4f toMatrix(BlockDisplay d) {
        var tr = d.getTransformation();
        return new Matrix4f()
                .translate(tr.getTranslation())
                .rotate(tr.getLeftRotation())
                .scale(tr.getScale())
                .rotate(tr.getRightRotation());
    }
}
