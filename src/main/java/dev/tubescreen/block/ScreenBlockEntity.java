package dev.tubescreen.block;

import dev.tubescreen.registry.ModBlocks;
import dev.tubescreen.util.ScreenUrlParser;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ScreenBlockEntity extends BlockEntity {
    public enum AspectMode {
        FIT("Вписать"),
        FILL("Заполнить"),
        STRETCH("Растянуть");

        public final String displayName;

        AspectMode(String displayName) {
            this.displayName = displayName;
        }

        public AspectMode next() {
            AspectMode[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    private BlockPos controllerPos;
    private int screenWidth = 1;
    private int screenHeight = 1;
    private boolean isController = true;

    private String url = "";
    private boolean paused = false;
    private long positionMs = 0L;
    private long lastUpdateEpochMs = System.currentTimeMillis();
    private long durationMs = 0L;
    private float volume = 0.8f;
    private boolean muted = false;
    private int audioRadius = 24;
    private boolean loop = false;
    private boolean emissive = true;
    private int seekVersion = 0;
    private AspectMode aspectMode = AspectMode.FILL;
    private final List<String> queue = new ArrayList<>();
    private int queueIndex = 0;

    public ScreenBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.SCREEN_BLOCK_ENTITY, pos, state);
        this.controllerPos = pos.toImmutable();
    }

    public void applyMultiblock(BlockPos ctrl, int width, int height, boolean controller) {
        this.controllerPos = ctrl.toImmutable();
        this.screenWidth = Math.max(1, width);
        this.screenHeight = Math.max(1, height);
        this.isController = controller;
        syncAndMarkDirty();
    }

    public void copyPlaybackFrom(ScreenBlockEntity other) {
        this.url = other.url;
        this.paused = other.paused;
        this.positionMs = other.getCurrentPositionMs();
        this.lastUpdateEpochMs = System.currentTimeMillis();
        this.durationMs = other.durationMs;
        this.volume = other.volume;
        this.muted = other.muted;
        this.audioRadius = other.audioRadius;
        this.loop = other.loop;
        this.emissive = other.emissive;
        this.aspectMode = other.aspectMode;
        this.queue.clear();
        this.queue.addAll(other.queue);
        this.queueIndex = Math.min(other.queueIndex, Math.max(0, this.queue.size() - 1));
    }

    public void setUrlAndPlay(String rawUrl) {
        String normalized = ScreenUrlParser.normalizeUrl(rawUrl);
        this.url = normalized;
        this.positionMs = 0L;
        this.durationMs = 0L;
        this.paused = false;
        this.seekVersion++;
        this.lastUpdateEpochMs = System.currentTimeMillis();
        if (!normalized.isBlank()) {
            int idx = queue.indexOf(normalized);
            if (idx >= 0) {
                queueIndex = idx;
            } else {
                queue.add(normalized);
                queueIndex = queue.size() - 1;
            }
        }
        syncAndMarkDirty();
    }

    public void clearVideo() {
        this.url = "";
        this.positionMs = 0L;
        this.durationMs = 0L;
        this.paused = true;
        this.lastUpdateEpochMs = System.currentTimeMillis();
        syncAndMarkDirty();
    }

    public void togglePaused() {
        this.positionMs = getCurrentPositionMs();
        this.paused = !this.paused;
        this.lastUpdateEpochMs = System.currentTimeMillis();
        syncAndMarkDirty();
    }

    public void seekTo(long targetMs) {
        long clamped = Math.max(0L, targetMs);
        if (durationMs > 0L) {
            clamped = Math.min(clamped, durationMs);
        }
        this.positionMs = clamped;
        this.seekVersion++;
        this.lastUpdateEpochMs = System.currentTimeMillis();
        syncAndMarkDirty();
    }

    public void setVolume(float vol) {
        this.volume = Math.max(0f, Math.min(1f, vol));
        if (this.volume > 0f && this.muted) {
            this.muted = false;
        }
        syncAndMarkDirty();
    }

    public void toggleMuted() {
        this.muted = !this.muted;
        syncAndMarkDirty();
    }

    public void setAudioRadius(int radius) {
        this.audioRadius = Math.max(4, Math.min(64, radius));
        syncAndMarkDirty();
    }

    public void cycleAspectMode() {
        this.aspectMode = this.aspectMode.next();
        syncAndMarkDirty();
    }

    public void toggleLoop() {
        this.loop = !this.loop;
        syncAndMarkDirty();
    }

    public void toggleEmissive() {
        this.emissive = !this.emissive;
        syncAndMarkDirty();
    }

    public void addToQueue(String rawUrl) {
        String norm = ScreenUrlParser.normalizeUrl(rawUrl);
        if (norm.isBlank()) return;
        if (queue.size() >= 50) return;
        queue.add(norm);
        if (url.isBlank()) {
            this.url = norm;
            this.queueIndex = queue.size() - 1;
            this.positionMs = 0L;
            this.paused = false;
            this.lastUpdateEpochMs = System.currentTimeMillis();
        }
        syncAndMarkDirty();
    }

    public void removeFromQueue(int index) {
        if (index < 0 || index >= queue.size()) return;
        queue.remove(index);
        if (queue.isEmpty()) {
            queueIndex = 0;
        } else if (queueIndex >= queue.size()) {
            queueIndex = queue.size() - 1;
        }
        syncAndMarkDirty();
    }

    public void playNextInQueue() {
        if (queue.isEmpty()) return;
        queueIndex = (queueIndex + 1) % queue.size();
        this.url = queue.get(queueIndex);
        this.positionMs = 0L;
        this.durationMs = 0L;
        this.paused = false;
        this.seekVersion++;
        this.lastUpdateEpochMs = System.currentTimeMillis();
        syncAndMarkDirty();
    }

    public void playPrevInQueue() {
        if (queue.isEmpty()) return;
        queueIndex = (queueIndex - 1 + queue.size()) % queue.size();
        this.url = queue.get(queueIndex);
        this.positionMs = 0L;
        this.durationMs = 0L;
        this.paused = false;
        this.seekVersion++;
        this.lastUpdateEpochMs = System.currentTimeMillis();
        syncAndMarkDirty();
    }

    public void setDurationMs(long durationMs) {
        if (durationMs > 0L && Math.abs(this.durationMs - durationMs) > 500L) {
            this.durationMs = durationMs;
            syncAndMarkDirty();
        }
    }

    public long getCurrentPositionMs() {
        long cur = positionMs;
        if (!paused && !url.isBlank()) {
            cur += Math.max(0L, System.currentTimeMillis() - lastUpdateEpochMs);
        }
        if (durationMs > 0L) {
            if (loop) {
                cur %= durationMs;
            } else if (cur > durationMs) {
                cur = durationMs;
            }
        }
        return cur;
    }

    public BlockPos getControllerPos() {
        return controllerPos == null ? pos : controllerPos;
    }

    public int getScreenWidth() {
        return screenWidth;
    }

    public int getScreenHeight() {
        return screenHeight;
    }

    public boolean isController() {
        return isController;
    }

    public String getUrl() {
        return url;
    }

    public boolean isPaused() {
        return paused;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public float getVolume() {
        return volume;
    }

    public boolean isMuted() {
        return muted;
    }

    public int getSeekVersion() {
        return seekVersion;
    }

    public int getAudioRadius() {
        return audioRadius;
    }

    public boolean isLoop() {
        return loop;
    }

    public boolean isEmissive() {
        return emissive;
    }

    public AspectMode getAspectMode() {
        return aspectMode;
    }

    public List<String> getQueue() {
        return Collections.unmodifiableList(queue);
    }

    public int getQueueIndex() {
        return queueIndex;
    }

    private void syncAndMarkDirty() {
        markDirty();
        if (world != null && !world.isClient) {
            BlockState state = getCachedState();
            world.updateListeners(pos, state, state, Block.NOTIFY_ALL);
        }
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        super.writeNbt(nbt, registryLookup);
        nbt.putLong("ControllerPos", getControllerPos().asLong());
        nbt.putInt("ScreenW", screenWidth);
        nbt.putInt("ScreenH", screenHeight);
        nbt.putBoolean("IsController", isController);
        nbt.putString("Url", url);
        nbt.putBoolean("Paused", paused);
        nbt.putLong("PositionMs", getCurrentPositionMs());
        nbt.putLong("LastUpdate", System.currentTimeMillis());
        nbt.putLong("DurationMs", durationMs);
        nbt.putFloat("Volume", volume);
        nbt.putBoolean("Muted", muted);
        nbt.putInt("AudioRadius", audioRadius);
        nbt.putBoolean("Loop", loop);
        nbt.putBoolean("Emissive", emissive);
        nbt.putInt("SeekVersion", seekVersion);
        nbt.putString("AspectMode", aspectMode.name());
        nbt.putInt("QueueIndex", queueIndex);
        NbtList qList = new NbtList();
        for (String q : queue) {
            qList.add(NbtString.of(q));
        }
        nbt.put("Queue", qList);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        super.readNbt(nbt, registryLookup);
        if (nbt.contains("ControllerPos")) {
            controllerPos = BlockPos.fromLong(nbt.getLong("ControllerPos"));
        }
        screenWidth = Math.max(1, nbt.getInt("ScreenW"));
        screenHeight = Math.max(1, nbt.getInt("ScreenH"));
        isController = !nbt.contains("IsController") || nbt.getBoolean("IsController");
        url = nbt.getString("Url");
        paused = nbt.getBoolean("Paused");
        positionMs = nbt.getLong("PositionMs");
        lastUpdateEpochMs = System.currentTimeMillis();
        durationMs = nbt.getLong("DurationMs");
        volume = nbt.contains("Volume") ? nbt.getFloat("Volume") : 0.8f;
        muted = nbt.getBoolean("Muted");
        audioRadius = nbt.contains("AudioRadius") ? Math.max(4, nbt.getInt("AudioRadius")) : 24;
        loop = nbt.getBoolean("Loop");
        emissive = !nbt.contains("Emissive") || nbt.getBoolean("Emissive");
        seekVersion = nbt.getInt("SeekVersion");
        if (nbt.contains("AspectMode")) {
            try {
                aspectMode = AspectMode.valueOf(nbt.getString("AspectMode"));
            } catch (IllegalArgumentException ignored) {
                aspectMode = AspectMode.FILL;
            }
        }
        queueIndex = nbt.getInt("QueueIndex");
        queue.clear();
        NbtList qList = nbt.getList("Queue", NbtElement.STRING_TYPE);
        for (int i = 0; i < qList.size(); i++) {
            queue.add(qList.getString(i));
        }
    }

    @Nullable
    @Override
    public Packet<ClientPlayPacketListener> toUpdatePacket() {
        return BlockEntityUpdateS2CPacket.create(this);
    }

    @Override
    public NbtCompound toInitialChunkDataNbt(RegistryWrapper.WrapperLookup registryLookup) {
        return createNbt(registryLookup);
    }
}
