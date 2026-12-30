package dev.tako.publichealthdisplay;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VisibilityTest {
    @Test void threeDimensionalRadiusAndVanish() {
        World world = mock(World.class);
        Player viewer = mock(Player.class), target = mock(Player.class);
        Location feet = new Location(world, 0, 0, 0);
        when(viewer.isOnline()).thenReturn(true);
        when(viewer.getWorld()).thenReturn(world);
        when(viewer.getLocation()).thenReturn(new Location(world, 6, 8, 0));
        when(viewer.canSee(target)).thenReturn(true);
        assertTrue(HealthDisplayPlugin.inRange(viewer, target, feet, 100));
        assertFalse(HealthDisplayPlugin.inRange(target, target, feet, 100));
        when(viewer.getLocation()).thenReturn(new Location(world, 6, 8, 0.01));
        assertFalse(HealthDisplayPlugin.inRange(viewer, target, feet, 100));
        when(viewer.getLocation()).thenReturn(feet);
        when(viewer.canSee(target)).thenReturn(false);
        assertFalse(HealthDisplayPlugin.inRange(viewer, target, feet, 100));
        when(viewer.canSee(target)).thenReturn(true);
        when(viewer.getWorld()).thenReturn(mock(World.class));
        assertFalse(HealthDisplayPlugin.inRange(viewer, target, feet, 100));
    }

    @Test void hideInvisibleDeadAndSpectators() {
        Player target = mock(Player.class);
        when(target.isValid()).thenReturn(true);
        when(target.isInvisible()).thenReturn(true);
        assertFalse(HealthDisplayPlugin.visibleTarget(target));
        when(target.isInvisible()).thenReturn(false);
        when(target.getGameMode()).thenReturn(GameMode.SPECTATOR);
        assertFalse(HealthDisplayPlugin.visibleTarget(target));
        when(target.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(target.isDead()).thenReturn(true);
        assertFalse(HealthDisplayPlugin.visibleTarget(target));
    }
}
