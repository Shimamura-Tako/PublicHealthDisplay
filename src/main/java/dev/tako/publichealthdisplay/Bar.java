package dev.tako.publichealthdisplay;

import net.minecraft.network.protocol.game.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Display;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

final class Bar {
    private static final org.bukkit.attribute.Attribute MAX_HEALTH = Protocol.maxHealth();
    private final Hearts.Animation animation = new Hearts.Animation();
    private final java.util.List<Layer> pixels = new java.util.ArrayList<>();
    private final Layer plain;
    private final float scale;

    Bar(float scale) {
        this.scale = scale;
        plain = new Layer(scale, false);
    }

    Hearts.Frame sample(Player target, double critical, Hud hud) {
        var maximum = target.getAttribute(MAX_HEALTH);
        var state = new Hearts.State(maximum == null ? 20 : maximum.getValue(),
                target.getHealth(), target.getAbsorptionAmount(),
                Hearts.Kind.status(target.hasPotionEffect(PotionEffectType.POISON),
                        target.hasPotionEffect(PotionEffectType.WITHER), target.isFrozen()),
                target.hasPotionEffect(PotionEffectType.REGENERATION));
        int tick = org.bukkit.Bukkit.getCurrentTick();
        return animation.update(state, hud.shake() ? critical : 0, tick,
                org.bukkit.Bukkit.isHardcore(), hud.flash());
    }

    void tick(Player target, Location feet, double height, Hearts.Frame frame, Hearts.Frame plainFrame,
              Set<Player> withFont, Set<Player> withoutFont) {
        Location anchor = feet.clone().add(0, target.getHeight() + height, 0);
        anchor.setYaw(0);
        anchor.setPitch(0);
        int groups = withFont.isEmpty() ? 0 : frame.groupCount();
        int size = frame.rowsPerGroup();
        for (int group = 0; group < groups; group++) {
            if (group == pixels.size()) pixels.add(new Layer(scale, true));
            int bottom = group * size;
            int top = Math.min(frame.rows(), bottom + size);
            double dy = bottom * frame.spacing() * scale * 0.025;
            pixels.get(group).sync(anchor.clone().add(0, dy, 0), frame, withFont, bottom, top);
        }
        while (pixels.size() > groups) pixels.removeLast().remove();
        plain.sync(anchor, plainFrame, withoutFont, 0, plainFrame.rows());
    }

    void remove() {
        pixels.forEach(Layer::remove);
        pixels.clear();
        plain.remove();
    }

    // Each group shares a display across all viewers using this style.
    private static final class Layer {
        private final float scale;
        private final boolean packed;
        private final Set<Player> audience = new HashSet<>();
        private Display.TextDisplay entity;
        private org.bukkit.World world;
        private Hearts.Frame last;

        Layer(float scale, boolean packed) {
            this.scale = scale;
            this.packed = packed;
        }

        private void setup(TextDisplay display) {
            display.setPersistent(false);
            display.setGravity(false);
            display.setInvulnerable(true);
            display.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
            display.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
            display.setTeleportDuration(1);
            display.setDefaultBackground(false);
            display.setBackgroundColor(Color.fromARGB(0));
            display.setShadowed(false);
            display.setSeeThrough(false);
            display.setLineWidth(1024);
            display.setAlignment(TextDisplay.TextAlignment.LEFT);
            display.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(scale), new AxisAngle4f()));
        }

        private static void send(Player viewer, net.minecraft.network.protocol.Packet<?> packet) {
            if (viewer.isOnline()) ((CraftPlayer) viewer).getHandle().connection.send(packet);
        }

        void sync(Location at, Hearts.Frame frame, Set<Player> wanted, int bottom, int top) {
            if (wanted.isEmpty()) {
                remove();
                return;
            }
            if (entity == null || world != at.getWorld()) {
                remove();
                world = at.getWorld();
                // Construct a metadata carrier only. It is never registered in the level.
                entity = new Display.TextDisplay(EntityType.TEXT_DISPLAY, ((CraftWorld) world).getHandle());
                setup((TextDisplay) entity.getBukkitEntity());
            }
            audience.removeIf(viewer -> {
                if (wanted.contains(viewer)) return false;
                send(viewer, new ClientboundRemoveEntitiesPacket(entity.getId()));
                return true;
            });
            if (entity.getX() != at.getX() || entity.getY() != at.getY() || entity.getZ() != at.getZ()) {
                entity.setPos(at.getX(), at.getY(), at.getZ());
                if (!audience.isEmpty()) {
                    var movement = Protocol.move(entity);
                    audience.forEach(v -> send(v, movement));
                }
            }
            if (!frame.equals(last)) {
                ((TextDisplay) entity.getBukkitEntity()).text(HeartText.render(frame, packed, bottom, top));
                var changed = entity.getEntityData().packDirty();
                if (changed != null && !audience.isEmpty()) {
                    var update = new ClientboundSetEntityDataPacket(entity.getId(), changed);
                    audience.forEach(v -> send(v, update));
                }
                last = frame;
            }
            for (Player viewer : wanted) {
                if (!audience.add(viewer)) continue;
                var spawn = new ClientboundAddEntityPacket(entity.getId(), entity.getUUID(),
                        entity.getX(), entity.getY(), entity.getZ(), 0, 0, EntityType.TEXT_DISPLAY,
                        0, net.minecraft.world.phys.Vec3.ZERO, 0);
                var metadata = new ClientboundSetEntityDataPacket(entity.getId(), entity.getEntityData().getNonDefaultValues());
                send(viewer, new ClientboundBundlePacket(java.util.List.of(spawn, metadata)));
            }
        }

        void remove() {
            if (entity == null) return;
            var despawn = new ClientboundRemoveEntitiesPacket(entity.getId());
            audience.forEach(v -> send(v, despawn));
            audience.clear();
            entity = null;
            world = null;
            last = null;
        }
    }
}
