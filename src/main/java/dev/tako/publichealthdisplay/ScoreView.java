package dev.tako.publichealthdisplay;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.scores.*;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.scoreboard.CraftScoreboard;
import org.bukkit.entity.Player;

import java.util.*;

import static net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.Action;
import static net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.*;

final class ScoreView extends ChannelDuplexHandler {
    record Label(UUID id, String name, Hearts.Frame frame, boolean packed,
                 net.kyori.adventure.text.Component display) {
        Label(UUID id, String name, Hearts.Frame frame, boolean packed) {
            this(id, name, frame, packed, null);
        }
    }
    private record Tag(PlayerTeam team, String owner, Label label) {}
    private static final String HANDLER = "publichealthdisplay";
    private final Channel channel;
    private final int mode;
    private final Scoreboard mirror = new Scoreboard();
    private final Map<UUID, String> profiles = new HashMap<>();
    private final Map<UUID, Component> tabNames = new HashMap<>();
    private final Map<String, Tag> tags = new HashMap<>();
    private final Map<String, Label> scores = new HashMap<>();
    private final String namespace = "phd_" + UUID.randomUUID().toString().substring(0, 8);
    private final Objective objective = mirror.addObjective(namespace, ObjectiveCriteria.DUMMY,
            Component.empty(), ObjectiveCriteria.RenderType.INTEGER, false, BlankFormat.INSTANCE);
    private final String viewerName;
    private String originalSlot;
    private Map<UUID, Label> last = Map.of();
    private ChannelHandlerContext context;
    private boolean changed;
    private boolean belowActive;
    private int serial;

    ScoreView(Player viewer, int mode) {
        this(((CraftPlayer) viewer).getHandle().connection.connection.channel,
                ((CraftScoreboard) viewer.getScoreboard()).getHandle(), mode, viewer.getName());
    }

    ScoreView(Channel channel, Scoreboard board, int mode) {
        this(channel, board, mode, "");
    }

    private ScoreView(Channel channel, Scoreboard board, int mode, String viewerName) {
        this.viewerName = viewerName;
        this.mode = mode;
        this.channel = channel;
        for (PlayerTeam team : board.getPlayerTeams()) {
            remember(createAddOrModifyPacket(team, true));
        }
        var below = board.getDisplayObjective(DisplaySlot.BELOW_NAME);
        originalSlot = below == null ? null : below.getName();
        channel.eventLoop().execute(() -> {
            if (channel.isActive() && channel.pipeline().get("packet_handler") != null) {
                channel.pipeline().addBefore("packet_handler", HANDLER, this);
            }
        });
    }

    @Override public void handlerAdded(ChannelHandlerContext ctx) {
        context = ctx;
    }

    void update(Map<UUID, Label> labels) {
        var snapshot = Map.copyOf(labels);
        channel.eventLoop().execute(() -> {
            if (context == null || !channel.isActive() || snapshot.equals(last) && !changed) return;
            last = snapshot;
            refresh();
        });
    }

    void close() {
        channel.eventLoop().execute(() -> {
            if (context == null) return;
            if (channel.isActive()) {
                last = Map.of();
                refresh();
            }
            channel.pipeline().remove(this);
            context = null;
        });
    }

    private void send(Object packet) {
        context.write(packet);
    }

    // All access to the local scoreboard and the outgoing state is confined to the channel event loop.
    @Override public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        if (message instanceof ClientboundSetPlayerTeamPacket teamPacket) {
            var team = remember(teamPacket);
            changed = true;
            if (teamPacket.getPlayerAction() == Action.REMOVE && team != null) {
                // A player moved onto our virtual team has already left its original team on the client.
                var remaining = teamPacket.getPlayers().stream().filter(name -> !tags.containsKey(name)).toList();
                if (remaining.isEmpty()) {
                    promise.setSuccess();
                    return;
                }
                if (remaining.size() != teamPacket.getPlayers().size()) {
                    message = createMultiplePlayerPacket(team, remaining, Action.REMOVE);
                }
            }
            if (teamPacket.getPlayerAction() == Action.ADD) {
                for (String name : teamPacket.getPlayers()) {
                    var tag = tags.remove(name);
                    if (tag != null) send(createRemovePacket(tag.team()));
                }
            }
        } else if (message instanceof ClientboundSetDisplayObjectivePacket slot && slot.getSlot() == DisplaySlot.BELOW_NAME) {
            originalSlot = slot.getObjectiveName();
            if (belowActive) {
                promise.setSuccess();
                return;
            }
        } else if (message instanceof ClientboundSetObjectivePacket packet
                && packet.getMethod() == ClientboundSetObjectivePacket.METHOD_REMOVE
                && packet.getObjectiveName().equals(originalSlot)) {
            originalSlot = null;
        } else if (message instanceof ClientboundPlayerInfoUpdatePacket info) {
            if (info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME)) {
                for (var entry : info.entries()) {
                    if (entry.displayName() == null) tabNames.remove(entry.profileId());
                    else tabNames.put(entry.profileId(), entry.displayName());
                }
                changed = true;
            }
            for (var entry : info.newEntries()) {
                if (entry.profile() != null) {
                    profiles.put(entry.profileId(), Protocol.profileName(entry.profile()));
                    changed = true;
                }
            }
        } else if (message instanceof ClientboundPlayerInfoRemovePacket removed) {
            removed.profileIds().forEach(profiles::remove);
            removed.profileIds().forEach(tabNames::remove);
            changed = true;
        }
        ctx.write(message, promise);
    }

    private PlayerTeam remember(ClientboundSetPlayerTeamPacket packet) {
        var name = packet.getName();
        var team = mirror.getPlayerTeam(name);
        if (packet.getTeamAction() == Action.REMOVE) {
            if (team != null) mirror.removePlayerTeam(team);
            return null;
        }
        if (team == null) team = mirror.addPlayerTeam(name);
        if (packet.getParameters().isPresent()) {
            var data = packet.getParameters().get();
            team.setDisplayName(data.getDisplayName());
            team.setPlayerPrefix(data.getPlayerPrefix());
            team.setPlayerSuffix(data.getPlayerSuffix());
            team.setColor(data.getColor());
            Protocol.teamOptions(team, data);
            team.unpackOptions(data.getOptions());
        }
        for (String owner : packet.getPlayers()) {
            if (packet.getPlayerAction() == Action.ADD) mirror.addPlayerToTeam(owner, team);
            else if (mirror.getPlayersTeam(owner) == team) mirror.removePlayerFromTeam(owner, team);
        }
        return team;
    }

    private void refresh() {
        var wanted = new HashMap<String, Label>();
        for (var label : last.values()) {
            var name = profiles.getOrDefault(label.id(), label.name());
            wanted.put(name, label);
        }
        tags.entrySet().removeIf(entry -> {
            if (wanted.containsKey(entry.getKey()) && mode == 1 && wanted.get(entry.getKey()).packed()) return false;
            removeTag(entry.getValue());
            return true;
        });
        if (mode == 1 && !wanted.isEmpty() && wanted.values().iterator().next().packed()) {
            clearScores();
            wanted.forEach(this::showTag);
        } else {
            showScores(wanted);
        }
        changed = false;
        context.flush();
    }

    private void removeTag(Tag tag) {
        send(createRemovePacket(tag.team()));
        var original = mirror.getPlayersTeam(tag.owner());
        if (original != null) send(createPlayerPacket(original, tag.owner(), Action.ADD));
    }

    private boolean visible(PlayerTeam original) {
        if (original == null) return true;
        var mine = mirror.getPlayersTeam(viewerName);
        return switch (original.getNameTagVisibility()) {
            case ALWAYS -> true;
            case NEVER -> false;
            case HIDE_FOR_OTHER_TEAMS -> mine == null || mine == original;
            case HIDE_FOR_OWN_TEAM -> mine != original;
        };
    }

    private void showTag(String name, Label label) {
        var original = mirror.getPlayersTeam(name);
        var prior = tags.get(name);
        if (!visible(original)) {
            if (prior != null) removeTag(tags.remove(name));
            return;
        }
        if (!changed && prior != null && prior.label().equals(label)) return;
        var team = prior == null ? new PlayerTeam(mirror, namespace + "_" + ++serial) : prior.team();
        if (original != null) {
            team.setColor(original.getColor());
            team.setCollisionRule(original.getCollisionRule());
            team.unpackOptions(original.packOptions());
        } else {
            team.setColor(net.minecraft.ChatFormatting.RESET);
            team.setCollisionRule(Team.CollisionRule.ALWAYS);
            team.unpackOptions(3);
        }
        var prefix = original == null ? Component.empty() : TagText.trimPrefix(original.getPlayerPrefix());
        var suffix = original == null ? Component.empty() : TagText.trimSuffix(original.getPlayerSuffix());
        if (prefix.getString().isEmpty() && suffix.getString().isEmpty()) {
            Component display = tabNames.get(label.id());
            var parts = TagText.decorations(display, name);
            if (parts == null && label.display() != null) {
                parts = TagText.decorations(io.papermc.paper.adventure.PaperAdventure.asVanilla(label.display()), name);
            }
            if (parts != null) {
                prefix = TagText.trimPrefix(parts.prefix());
                suffix = TagText.trimSuffix(parts.suffix());
                if (parts.color() != null) team.setColor(parts.color());
            }
        }
        var formatted = Component.empty().append(prefix).append(name).append(suffix);
        int width = TagText.width(formatted);
        team.setPlayerPrefix(TagText.above(label.frame(), width).copy().append(prefix));
        team.setPlayerSuffix(suffix);
        team.getPlayers().add(name);
        send(createAddOrModifyPacket(team, prior == null));
        tags.put(name, new Tag(team, name, label));
    }

    private void showScores(Map<String, Label> wanted) {
        if (wanted.isEmpty()) {
            clearScores();
            return;
        }
        boolean activate = !belowActive;
        if (activate) {
            send(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_ADD));
            belowActive = true;
        }
        scores.keySet().removeIf(name -> {
            if (wanted.containsKey(name)) return false;
            send(new ClientboundResetScorePacket(name, objective.getName()));
            return true;
        });
        wanted.forEach((name, label) -> {
            if (!label.equals(scores.put(name, label))) {
                send(new ClientboundSetScorePacket(name, objective.getName(), 0, Optional.empty(),
                        Optional.of(TagText.below(label.frame(), label.packed()))));
            }
        });
        if (activate) {
            send(new ClientboundSetDisplayObjectivePacket(DisplaySlot.BELOW_NAME, objective));
        }
    }


    private void clearScores() {
        if (!belowActive) return;
        var previous = originalSlot == null ? null : new Objective(mirror, originalSlot, ObjectiveCriteria.DUMMY,
                Component.empty(), ObjectiveCriteria.RenderType.INTEGER, false, BlankFormat.INSTANCE);
        send(new ClientboundSetDisplayObjectivePacket(DisplaySlot.BELOW_NAME, previous));
        send(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_REMOVE));
        scores.clear();
        belowActive = false;
    }
}
