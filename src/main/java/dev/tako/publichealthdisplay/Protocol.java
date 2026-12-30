package dev.tako.publichealthdisplay;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.Parameters;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

import java.lang.reflect.Method;
import java.util.function.Function;

// Paper 1.21.4 sends team options as strings. Newer releases use enums and
// renamed the profile and font accessors. Resolve those differences once.
final class Protocol {
    private static final Function<net.minecraft.world.entity.Entity, net.minecraft.network.protocol.Packet<?>> MOVE = movement();

    static org.bukkit.attribute.Attribute maxHealth() { return attribute("MAX_HEALTH"); }
    static org.bukkit.attribute.Attribute armor() { return Armor.VALUE; }
    private static class Armor { static final org.bukkit.attribute.Attribute VALUE = attribute("ARMOR"); }

    private static org.bukkit.attribute.Attribute attribute(String name) {
        var type = org.bukkit.attribute.Attribute.class;
        try {
            try {
                return (org.bukkit.attribute.Attribute) type.getField(name).get(null);
            } catch (NoSuchFieldException old) {
                return (org.bukkit.attribute.Attribute) type.getField("GENERIC_" + name).get(null);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Function<net.minecraft.world.entity.Entity, net.minecraft.network.protocol.Packet<?>> movement() {
        String packets = "net.minecraft.network.protocol.game.";
        var entity = net.minecraft.world.entity.Entity.class;
        try {
            try {
                var modern = Class.forName(packets + "ClientboundEntityPositionSyncPacket").getMethod("of", entity);
                return value -> {
                    try {
                        return (net.minecraft.network.protocol.Packet<?>) modern.invoke(null, value);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                };
            } catch (ClassNotFoundException old) {
                var legacy = Class.forName(packets + "ClientboundTeleportEntityPacket").getConstructor(entity);
                return value -> {
                    try {
                        return (net.minecraft.network.protocol.Packet<?>) legacy.newInstance(value);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                };
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static net.minecraft.network.protocol.Packet<?> move(net.minecraft.world.entity.Entity entity) {
        return MOVE.apply(entity);
    }

    private static final Method PROFILE_NAME = method(GameProfile.class, "name", "getName");
    private static final Method VISIBILITY = method(Parameters.class, "getNametagVisibility");
    private static final Method COLLISION = method(Parameters.class, "getCollisionRule");
    private static final Function<Style, Style> FONT = tagFont();

    private static Method method(Class<?> owner, String... names) {
        for (String name : names) {
            try {
                return owner.getMethod(name);
            } catch (NoSuchMethodException ignored) {}
        }
        throw new IllegalStateException(owner.getName());
    }

    private static Object read(Method method, Object instance) {
        try {
            return method.invoke(instance);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static String profileName(GameProfile profile) {
        return (String) read(PROFILE_NAME, profile);
    }

    static void teamOptions(PlayerTeam team, Parameters data) {
        Object visibility = read(VISIBILITY, data);
        Object collision = read(COLLISION, data);
        for (var option : Team.Visibility.values()) {
            if (option == visibility || option.name.equals(visibility)) team.setNameTagVisibility(option);
        }
        for (var option : Team.CollisionRule.values()) {
            if (option == collision || option.name.equals(collision)) team.setCollisionRule(option);
        }
    }

    private static Function<Style, Style> tagFont() {
        try {
            String path = "publichealth:tag";
            Object font;
            Class<?> type;
            try {
                type = Class.forName("net.minecraft.resources.ResourceLocation");
                try {
                    font = type.getMethod("parse", String.class).invoke(null, path);
                } catch (NoSuchMethodException legacy) {
                    font = type.getConstructor(String.class).newInstance(path);
                }
            } catch (ClassNotFoundException newer) {
                var id = Class.forName("net.minecraft.resources.Identifier");
                var resource = Class.forName("net.minecraft.network.chat.FontDescription$Resource");
                type = Class.forName("net.minecraft.network.chat.FontDescription");
                font = resource.getConstructor(id).newInstance(id.getMethod("parse", String.class).invoke(null, path));
            }
            Method withFont = Style.class.getMethod("withFont", type);
            Object value = font;
            return style -> {
                try {
                    return (Style) withFont.invoke(style, value);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            };
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Style font(Style style) {
        return FONT.apply(style);
    }

    private static final Function<String, Component> SPRITE = spriteFactory();

    private static Function<String, Component> spriteFactory() {
        try {
            var id = Class.forName("net.minecraft.resources.Identifier");
            var sprite = Class.forName("net.minecraft.network.chat.contents.objects.AtlasSprite");
            var object = Class.forName("net.minecraft.network.chat.contents.objects.ObjectInfo");
            var parse = id.getMethod("parse", String.class);
            var constructor = sprite.getConstructor(id, id);
            var factory = Component.class.getMethod("object", object);
            Object gui = parse.invoke(null, "minecraft:gui");
            return name -> {
                try {
                    return (Component) factory.invoke(null, constructor.newInstance(gui, parse.invoke(null, "minecraft:" + name)));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            };
        } catch (ReflectiveOperationException older) {
            return null;
        }
    }

    static Component plain(Hearts.Icon icon, boolean flash) {
        if (SPRITE != null) return SPRITE.apply(HeartText.sprite(icon, flash && icon.kind() != Hearts.Kind.GOLD));
        int color = icon.points() == 0 ? 0x777777 : switch (icon.kind()) {
            case RED -> 0xff3333;
            case POISON -> 0xaaa32c;
            case WITHER -> 0x353535;
            case ICE -> 0x67dafc;
            case GOLD -> 0xffcd39;
            default -> throw new IllegalStateException();
        };
        if (flash && icon.kind() != Hearts.Kind.GOLD) color = 0xffffff;
        return Component.literal(switch (icon.points()) {
            case 0 -> "♡";
            case 1 -> "◐";
            default -> "♥";
        }).withColor(color);
    }
}
