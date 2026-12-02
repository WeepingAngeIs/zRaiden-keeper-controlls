package dev.anya.raidkeeper.uitest.mixin;

import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read the native rendered hover flag; never override it. */
@Mixin(AbstractWidget.class)
public interface WidgetHoverAccessor {
    @Accessor("isHovered") boolean raidkeeperUi$isHovered();
}
