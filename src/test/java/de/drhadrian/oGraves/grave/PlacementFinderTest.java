package de.drhadrian.oGraves.grave;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Where tombstones go: pure logic, no server needed. */
class PlacementFinderTest {

    /** Blocked positions, encoded as "x,y,z". */
    private final Set<String> blocked = new HashSet<>();

    private PlacementFinder.Spot find(final int x, final int y, final int z, final int radius) {
        return PlacementFinder.find(x, y, z, -64, 320, radius, (bx, by, bz) -> !this.blocked.contains(bx + "," + by + "," + bz));
    }

    @Test
    void exactSpotWhenBothBlocksAreFree() {
        assertEquals(new PlacementFinder.Spot(10, 64, -3), this.find(10, 64, -3, 3));
    }

    @Test
    void movesNextToABlockedBase() {
        this.blocked.add("0,64,0");
        final PlacementFinder.Spot spot = this.find(0, 64, 0, 3);
        assertEquals(64, spot.y(), "same height is preferred");
        assertEquals(1, Math.abs(spot.x()) + Math.abs(spot.z()), "a direct neighbour");
    }

    @Test
    void movesWhenOnlyTheHeadPositionIsBlocked() {
        this.blocked.add("0,65,0");
        final PlacementFinder.Spot spot = this.find(0, 64, 0, 3);
        assertEquals(false, spot.x() == 0 && spot.z() == 0 && spot.y() == 64);
    }

    @Test
    void prefersGoingUpOverDownAtTheSameDistance() {
        // block the whole layer at 64 and 65 within radius 1 except straight up/down
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                this.blocked.add(dx + ",64," + dz);
            }
        }
        final PlacementFinder.Spot spot = this.find(0, 64, 0, 1);
        assertEquals(new PlacementFinder.Spot(0, 65, 0), spot);
    }

    @Test
    void nullWhenNothingFitsWithinTheRadius() {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    this.blocked.add(dx + "," + (64 + dy) + "," + dz);
                }
            }
        }
        assertNull(this.find(0, 64, 0, 1));
        assertNull(this.find(0, 64, 0, 0), "radius 0 only tries the death spot");
    }

    @Test
    void staysInsideTheWorldHeight() {
        assertEquals(new PlacementFinder.Spot(0, 318, 0), this.find(0, 400, 0, 0), "the head must fit below the build limit");
        assertEquals(new PlacementFinder.Spot(0, -64, 0), this.find(0, -100, 0, 0));
        assertNull(PlacementFinder.find(0, 0, 0, 0, 1, 3, (x, y, z) -> true), "a world one block high can't hold a tombstone");
    }
}
