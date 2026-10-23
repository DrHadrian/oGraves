package de.drhadrian.oGraves.display;

import de.drhadrian.oGraves.display.HeadstoneModel.Part;
import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The headstone model: it fits its block, the head rests on it, the engraving fits on the stone. */
class HeadstoneModelTest extends PluginTestBase {

    private static List<Part> stone() {
        return HeadstoneModel.PARTS.stream().filter(p -> !p.block().equals("minecraft:moss_block")).toList();
    }

    @Test
    void everyPartIsARealBlock() {
        for (final Part part : HeadstoneModel.PARTS) {
            assertDoesNotThrow(() -> Bukkit.createBlockData(part.block()), part.block());
            final Material material = Material.matchMaterial(part.block());
            assertTrue(material != null && material.isBlock() && material != Material.BARRIER, part.block());
        }
    }

    @Test
    void theModelStaysInsideItsBlock() {
        for (final Part part : HeadstoneModel.PARTS) {
            assertTrue(part.width() > 0 && part.height() > 0 && part.depth() > 0, part.toString());
            assertTrue(part.x() >= -8 && part.maxX() <= 8, "x " + part);
            assertTrue(part.z() >= -8 && part.maxZ() <= 8, "z " + part);
            assertTrue(part.y() >= 0 && part.maxY() <= 16, "y " + part);
        }
    }

    @Test
    void theHeadRestsOnTheStone() {
        final float top = (float) stone().stream().mapToDouble(Part::maxY).max().orElseThrow();
        assertEquals(16f, top, "the head block above starts exactly where the stone ends");
        final Part crown = stone().stream().filter(p -> p.maxY() == 16f).findFirst().orElseThrow();
        assertTrue(crown.x() <= -3 && crown.maxX() >= 3, "the crown is wide enough to carry the 8 pixel head");
        assertEquals(0f, (float) stone().stream().mapToDouble(Part::y).min().orElseThrow(), "it stands on the ground");
    }

    @Test
    void theFrontIsFlatWhereTheEngravingGoes() {
        final Part body = stone().stream().filter(p -> p.y() <= HeadstoneModel.ENGRAVING_CENTRE && p.maxY() >= HeadstoneModel.ENGRAVING_CENTRE
            && p.maxZ() == HeadstoneModel.FRONT).findFirst().orElseThrow();
        final float scale = HeadstoneModel.MAX_TEXT_SCALE;
        final float bottom = HeadstoneModel.textBottom(scale) * 16;
        final float top = bottom + HeadstoneModel.textHeight(scale) * 16;
        assertTrue(bottom >= body.y() && top <= body.maxY(), "the biggest engraving fits the face: " + bottom + ".." + top);
        assertTrue(HeadstoneModel.ENGRAVING_WIDTH * 16 <= body.width(), "the engraving is narrower than the stone");
        for (final Part moss : HeadstoneModel.PARTS) {
            if (moss.block().equals("minecraft:moss_block") && moss.maxZ() > HeadstoneModel.FRONT) {
                final boolean overlapsVertically = moss.y() < top && moss.maxY() > bottom;
                final boolean overlapsSideways = moss.x() < HeadstoneModel.ENGRAVING_WIDTH * 8 && moss.maxX() > -HeadstoneModel.ENGRAVING_WIDTH * 8;
                assertFalse(overlapsVertically && overlapsSideways, "moss covers the engraving: " + moss);
            }
        }
    }

    @Test
    void theEngravingIsOnTheSideTheFaceLooksAt() {
        assertEquals(180f, HeadstoneModel.modelYaw(0f));
        assertEquals(270f, HeadstoneModel.modelYaw(90f));
        assertEquals(0f, HeadstoneModel.modelYaw(180f));
        assertEquals(157.5f, HeadstoneModel.modelYaw(337.5f));
        for (int step = 0; step < 16; step++) {
            final float yaw = HeadstoneModel.modelYaw(step * 22.5f);
            assertTrue(yaw >= 0 && yaw < 360, "yaw " + yaw);
        }
    }

    @Test
    void shortNamesAreEngravedLongOnesGetRip() {
        assertTrue(HeadstoneModel.engravesName("Steve"));
        assertTrue(HeadstoneModel.engravesName("DrHadrian1"), "10 characters still fit");
        assertFalse(HeadstoneModel.engravesName("DrHadrian12"));
        assertFalse(HeadstoneModel.engravesName("Sixteen_Letters1"));
        assertFalse(HeadstoneModel.engravesName(""));

        final Component name = HeadstoneModel.engraving("Steve");
        assertEquals("Steve", assertInstanceOf(TextComponent.class, name).content());
        assertEquals(HeadstoneModel.ENGRAVING_COLOR, name.color());
        final Component rip = HeadstoneModel.engraving("Sixteen_Letters1");
        assertEquals("ograves.tombstone.engraving", assertInstanceOf(TranslatableComponent.class, rip).key());
        assertEquals(HeadstoneModel.ENGRAVING_COLOR, rip.color());
        assertEquals(3, HeadstoneModel.engravingLength("Sixteen_Letters1"));
    }

    @Test
    void textShrinksToFitButNeverGrowsPastTheMaximum() {
        float previous = Float.MAX_VALUE;
        for (int length = 1; length <= HeadstoneModel.MAX_NAME_LENGTH; length++) {
            final float scale = HeadstoneModel.textScale(length);
            assertTrue(scale > 0 && scale <= HeadstoneModel.MAX_TEXT_SCALE, "scale " + scale);
            assertTrue(scale <= previous, "longer text is never bigger");
            assertTrue(HeadstoneModel.textWidth(length, scale) <= HeadstoneModel.ENGRAVING_WIDTH + 1e-4f, "width at length " + length);
            previous = scale;
        }
        assertEquals(HeadstoneModel.MAX_TEXT_SCALE, HeadstoneModel.textScale(3), "RIP and short names use the full size");
        assertEquals(HeadstoneModel.MAX_TEXT_SCALE, HeadstoneModel.textScale(0));
    }
}
