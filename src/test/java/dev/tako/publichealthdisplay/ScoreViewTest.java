package dev.tako.publichealthdisplay;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.scores.*;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ScoreViewTest {
    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private final UUID id = UUID.randomUUID();
    private final Scoreboard board = new Scoreboard();
    private final EmbeddedChannel channel = new EmbeddedChannel();

    private ScoreView view(int mode) {
        channel.pipeline().addLast("packet_handler", new ChannelDuplexHandler());
        var view = new ScoreView(channel, board, mode);
        channel.runPendingTasks();
        return view;
    }

    private void show(ScoreView view, boolean packed) {
        var frame = Hearts.frame(new Hearts.State(20, 13, 0, Hearts.Kind.RED, false), 4, 0, false);
        view.update(Map.of(id, new ScoreView.Label(id, "Alice", frame, packed)));
        channel.runPendingTasks();
        channel.checkException();
    }

    @Test void teamRestoresPrefixSuffixAndOriginalMembership() {
        var team = board.addPlayerTeam("rank");
        board.addPlayerToTeam("Alice", team);
        team.setPlayerPrefix(Component.literal("[VIP] "));
        team.setPlayerSuffix(Component.literal(" ★"));
        var view = view(1);
        show(view, true);
        ClientboundSetPlayerTeamPacket create = channel.readOutbound();
        assertEquals(ClientboundSetPlayerTeamPacket.Action.ADD, create.getTeamAction());
        var data = create.getParameters().orElseThrow();
        assertTrue(data.getPlayerPrefix().getString().endsWith("[VIP] "));
        assertEquals(" ★", data.getPlayerSuffix().getString());
        assertSame(team, board.getPlayersTeam("Alice"));
        show(view, true);
        assertNull(channel.readOutbound());
        team.setPlayerPrefix(Component.literal("[New] "));
        channel.writeOutbound(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, false));
        channel.readOutbound();
        show(view, true);
        ClientboundSetPlayerTeamPacket update = channel.readOutbound();
        assertTrue(update.getParameters().orElseThrow().getPlayerPrefix().getString().endsWith("[New] "));
        view.close();
        channel.runPendingTasks();
        ClientboundSetPlayerTeamPacket remove = channel.readOutbound();
        assertEquals(ClientboundSetPlayerTeamPacket.Action.REMOVE, remove.getTeamAction());
        ClientboundSetPlayerTeamPacket restore = channel.readOutbound();
        assertEquals("rank", restore.getName());
        assertEquals(ClientboundSetPlayerTeamPacket.Action.ADD, restore.getPlayerAction());
        assertNull(channel.readOutbound());
        channel.finishAndReleaseAll();
    }

    @Test void belowNameSlotRestoredAfterOtherPluginSwitchesObjective() {
        var view = view(2);
        show(view, true);
        assertInstanceOf(ClientboundSetObjectivePacket.class, channel.readOutbound());
        assertInstanceOf(ClientboundSetScorePacket.class, channel.readOutbound());
        ClientboundSetDisplayObjectivePacket slot = channel.readOutbound();
        assertEquals(DisplaySlot.BELOW_NAME, slot.getSlot());
        var other = board.addObjective("other", ObjectiveCriteria.DUMMY, Component.empty(),
                ObjectiveCriteria.RenderType.INTEGER, false, BlankFormat.INSTANCE);
        channel.writeOutbound(new ClientboundSetDisplayObjectivePacket(DisplaySlot.BELOW_NAME, other));
        assertNull(channel.readOutbound());
        view.update(Map.of());
        channel.runPendingTasks();
        ClientboundSetDisplayObjectivePacket restored = channel.readOutbound();
        assertEquals("other", restored.getObjectiveName());
        assertInstanceOf(ClientboundSetObjectivePacket.class, channel.readOutbound());
        view.close();
        channel.runPendingTasks();
        channel.finishAndReleaseAll();
    }

    @Test void profileNicknameAndDecorationsArePreserved() throws Exception {
        var view = view(1);
        var profile = new com.mojang.authlib.GameProfile(id, "Nick");
        var constructor = ClientboundPlayerInfoUpdatePacket.Entry.class.getConstructors()[0];
        var display = Component.literal("[VIP] Nick ★");
        var entry = (ClientboundPlayerInfoUpdatePacket.Entry) (constructor.getParameterCount() == 7
                ? constructor.newInstance(id, profile, true, 0, net.minecraft.world.level.GameType.SURVIVAL, display, null)
                : constructor.newInstance(id, profile, true, 0, net.minecraft.world.level.GameType.SURVIVAL, display, true, 0, null));
        channel.writeOutbound(new ClientboundPlayerInfoUpdatePacket(java.util.EnumSet.of(
                ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,
                ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME), entry));
        channel.readOutbound();
        show(view, true);
        ClientboundSetPlayerTeamPacket packet = channel.readOutbound();
        assertEquals(java.util.List.of("Nick"), java.util.List.copyOf(packet.getPlayers()));
        var params = packet.getParameters().orElseThrow();
        assertTrue(params.getPlayerPrefix().getString().endsWith("[VIP] "));
        assertEquals(" ★", params.getPlayerSuffix().getString());
        view.close();
        channel.runPendingTasks();
        channel.finishAndReleaseAll();
    }

    @Test void modeOneDropsOnlyTrailingWhitespace() {
        var team = board.addPlayerTeam("rank");
        board.addPlayerToTeam("Alice", team);
        team.setPlayerPrefix(Component.literal("  [VIP] "));
        team.setPlayerSuffix(Component.literal(" \u00a0"));
        var view = view(1);
        show(view, true);
        ClientboundSetPlayerTeamPacket packet = channel.readOutbound();
        var data = packet.getParameters().orElseThrow();
        assertEquals("", data.getPlayerSuffix().getString());
        assertFalse(data.getPlayerPrefix().getString().endsWith("  [VIP] "));
        assertTrue(data.getPlayerPrefix().getString().endsWith("[VIP] "));
        assertEquals(" \u00a0", team.getPlayerSuffix().getString());
        var suffix = Component.literal(" ★").withStyle(net.minecraft.ChatFormatting.GOLD).append("  ");
        var trimmed = TagText.trimSuffix(suffix);
        assertEquals(" ★", trimmed.getString());
        assertEquals(net.minecraft.ChatFormatting.GOLD.getColor().intValue(),
                trimmed.getSiblings().getFirst().getStyle().getColor().getValue());
        view.close();
        channel.runPendingTasks();
        channel.finishAndReleaseAll();
    }

    @Test void neverExposeHiddenTeam() {
        var team = board.addPlayerTeam("hidden");
        board.addPlayerToTeam("Alice", team);
        team.setNameTagVisibility(Team.Visibility.NEVER);
        var view = view(1);
        show(view, true);
        assertNull(channel.readOutbound());
        view.close();
        channel.runPendingTasks();
        channel.finishAndReleaseAll();
    }
}
