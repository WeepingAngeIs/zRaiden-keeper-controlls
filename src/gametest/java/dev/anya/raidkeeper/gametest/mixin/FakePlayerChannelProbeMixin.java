package dev.anya.raidkeeper.gametest.mixin;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Test harness only: a native FakePlayer has no Netty channel or negotiated payloads.
 * NeoForge's default capability probe otherwise dereferences that absent channel
 * during real dimension changes. All three hasChannel overloads delegate here.
 * Packet sending, teleportation, and raid behavior retain their native methods.
 */
@Mixin(targets = "net.neoforged.neoforge.common.util.FakePlayer$FakePlayerNetHandler", remap = false)
public abstract class FakePlayerChannelProbeMixin implements ICommonPacketListener {
    @Override
    public boolean hasChannel(ResourceLocation payloadId) {
        return false;
    }
}
