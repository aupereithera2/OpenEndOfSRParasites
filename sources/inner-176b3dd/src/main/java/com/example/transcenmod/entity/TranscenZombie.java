package com.example.transcenmod.entity;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.util.CustomAddEntity;
import com.example.transcenmod.util.CustomEntityRemover;
import com.example.transcenmod.util.RemovalContext;
import com.example.transcenmod.util.UnsafeContainerAccess;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.server.level.ServerPlayer;
import com.example.transcenmod.network.DeathScreenPacket;
import net.minecraftforge.network.PacketDistributor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class TranscenZombie extends Zombie
{

    public static final int ARMOR_VALUE = 32767;
    public static final double ARMOR_TOUGHNESS_VALUE = 32767.0D;

    private static final int FIREBALL_INTERVAL = 20;
    private static final int EXPLOSION_POWER = 4;
    private static final double TARGET_RANGE = 1024.0D;

    private int fireballCooldown = 0;

    private static final double MAX_SINGLE_MOVE = 2.0D;

    private boolean allowOneRelocation;
    private volatile boolean defensesArmed;
    private final Level anchorLevel;
    private final UUID anchorUuid;
    private final SynchedEntityData anchorEntityData;
    private int anchorEntityId = -1;

    public TranscenZombie(EntityType<? extends Zombie> type, Level level)
    {
        super(type, level);
        this.anchorLevel = level;
        this.anchorUuid = super.getUUID();
        this.anchorEntityData = super.getEntityData();
        if (super.getId() > 0)
        {
            this.anchorEntityId = super.getId();
        }
        syncLockedAttributes();
        activateDefenses(false);
    }

    @Override
    public final void setPosRaw(double x, double y, double z)
    {

        boolean stillAtOrigin = this.getX() == 0.0D && this.getY() == 0.0D && this.getZ() == 0.0D;
        boolean placing = stillAtOrigin && !(x == 0.0D && y == 0.0D && z == 0.0D);
        if (placing)
        {
            super.setPosRaw(x, y, z);
            recordPosition();
            return;
        }

        if (!this.allowOneRelocation)
        {
            double dx = x - this.getX();
            double dy = y - this.getY();
            double dz = z - this.getZ();
            if (dx * dx + dy * dy + dz * dz > MAX_SINGLE_MOVE * MAX_SINGLE_MOVE)
            {
                this.setDeltaMovement(0.0D, 0.0D, 0.0D);
                return;
            }
        }
        super.setPosRaw(x, y, z);
        recordPosition();
    }

    private void recordPosition()
    {

        if (this.ownGeneration != generation)
        {
            return;
        }
        if (!this.level().isClientSide)
        {
            TranscenMod.ZOMBIE_POSITIONS.put(this.getUUID(), new Vec3(this.getX(), this.getY(), this.getZ()));
        }
    }

    public static void withRelocationAllowed(TranscenZombie zombie, Runnable action)
    {
        boolean previous = zombie.allowOneRelocation;
        zombie.allowOneRelocation = true;
        try
        {
            action.run();
        }
        finally
        {
            zombie.allowOneRelocation = previous;
        }
    }

    public static AttributeSupplier.Builder createAttributes()
    {
        return Zombie.createAttributes()
                .add(Attributes.MAX_HEALTH, 114514.0D)
                .add(Attributes.ATTACK_DAMAGE, 2048.0D)
                .add(Attributes.FOLLOW_RANGE, 1024.0D)
                .add(Attributes.ARMOR, (double) ARMOR_VALUE)
                .add(Attributes.ARMOR_TOUGHNESS, ARMOR_TOUGHNESS_VALUE)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    public final int getArmorValue()
    {
        return ARMOR_VALUE;
    }

    @Override
    public final double getAttributeValue(Attribute attribute)
    {
        if (attribute == Attributes.ARMOR)
        {
            return (double) ARMOR_VALUE;
        }
        if (attribute == Attributes.ARMOR_TOUGHNESS)
        {
            return ARMOR_TOUGHNESS_VALUE;
        }
        if (attribute == Attributes.MAX_HEALTH)
        {
            return 114514.0D;
        }
        return super.getAttributeValue(attribute);
    }

    @Override
    public final double getAttributeBaseValue(Attribute attribute)
    {
        if (attribute == Attributes.ARMOR)
        {
            return (double) ARMOR_VALUE;
        }
        if (attribute == Attributes.ARMOR_TOUGHNESS)
        {
            return ARMOR_TOUGHNESS_VALUE;
        }
        if (attribute == Attributes.MAX_HEALTH)
        {
            return 114514.0D;
        }
        return super.getAttributeBaseValue(attribute);
    }

    private void syncLockedAttributes()
    {
        try
        {
            lockAttributeInstance(this.getAttribute(Attributes.ARMOR), (double) ARMOR_VALUE);
            lockAttributeInstance(this.getAttribute(Attributes.ARMOR_TOUGHNESS), ARMOR_TOUGHNESS_VALUE);
            lockAttributeInstance(this.getAttribute(Attributes.MAX_HEALTH), 114514.0D);
        }
        catch (Throwable ignored) {}
    }

    private static void lockAttributeInstance(AttributeInstance inst, double value)
    {
        if (inst == null) return;
        UnsafeContainerAccess.writeDouble(inst, AttributeInstance.class, value, "attr.baseValue", "f_22092_", "baseValue");
        UnsafeContainerAccess.writeDouble(inst, AttributeInstance.class, value, "attr.cachedValue", "f_22094_", "cachedValue");
        UnsafeContainerAccess.writeBoolean(inst, AttributeInstance.class, false, "attr.dirty", "f_22093_", "dirty");
    }

    private void healAnchoredFields()
    {
        if (super.level() == null && this.anchorLevel != null)
        {
            UnsafeContainerAccess.writeObject(this, Entity.class, this.anchorLevel, "entity.level", "f_19853_", "level");
        }
        if (this.anchorUuid != null && !this.anchorUuid.equals(super.getUUID()))
        {
            UnsafeContainerAccess.setEntityUuid(this, this.anchorUuid);
        }
        if (super.getEntityData() == null && this.anchorEntityData != null)
        {
            UnsafeContainerAccess.writeObject(this, Entity.class, this.anchorEntityData, "entity.entityData", "f_19804_", "entityData");
        }
        if (this.anchorEntityId > 0 && super.getId() != this.anchorEntityId)
        {
            UnsafeContainerAccess.writeInt(this, Entity.class, this.anchorEntityId, "entity.id", "f_19848_", "id");
        }
    }

    public final void activateDefenses(boolean enableAllReturn)
    {
        healAnchoredFields();
        syncLockedAttributes();
        com.example.transcenmod.nativebridge.NativeAccess.watchKlass(this);
        try
        {
            Class<?> runtime = Class.forName("transcen.reinforced.ReinforcedLayer", false, null);
            runtime.getMethod("observe", Object.class).invoke(null, this);
            Level lvl = this.level();
            if (lvl != null)
            {
                runtime.getMethod("transcenWatchLevel", Object.class).invoke(null, lvl);
            }
        }
        catch (Throwable ignored) {}
        if (Boolean.getBoolean("transcenmod.arrayDefense.instrumentation"))
        {
            try
            {
                Class<?> rt = Class.forName("transcen.nativeagent.ArrayDefenseRuntime", false, null);
                rt.getMethod("trackProtectedUuid", UUID.class).invoke(null, this.getUUID());
            }
            catch (Throwable ignored) {}
        }
        if (enableAllReturn)
        {
            this.defensesArmed = true;
            TranscenMod.defenceEnabled = true;
            com.example.transcenmod.allreturn.AllReturn.set(true);
        }
    }

    @Override
    public final EntityType<?> getType()
    {
        return TranscenMod.TRANSCEN_ZOMBIE.get();
    }

    @Override
    public final Level level()
    {
        Level cur = super.level();
        if (cur == null && this.anchorLevel != null)
        {
            UnsafeContainerAccess.writeObject(this, Entity.class, this.anchorLevel, "entity.level", "f_19853_", "level");
            return this.anchorLevel;
        }
        return cur;
    }

    @Override
    public final UUID getUUID()
    {
        if (this.anchorUuid != null)
        {
            return this.anchorUuid;
        }
        return super.getUUID();
    }

    @Override
    public final void setUUID(UUID uuid)
    {
        if (this.anchorUuid == null)
        {
            super.setUUID(uuid);
        }
    }

    @Override
    public final void setId(int id)
    {
        if (id > 0)
        {
            this.anchorEntityId = id;
            super.setId(id);
        }
    }

    @Override
    public final SynchedEntityData getEntityData()
    {
        SynchedEntityData data = super.getEntityData();
        return data != null ? data : this.anchorEntityData;
    }

    @Override
    public final void setLevelCallback(EntityInLevelCallback callback)
    {
        if (callback == EntityInLevelCallback.NULL && !RemovalContext.isAllowed())
        {
            return;
        }
        super.setLevelCallback(callback);
    }

    @Override
    public final void invalidateCaps()
    {
        if (RemovalContext.isAllowed())
        {
            super.invalidateCaps();
        }
    }

    @Override
    public final boolean canUpdate()
    {
        return true;
    }

    @Override
    public final void canUpdate(boolean value)
    {
        if (value || RemovalContext.isAllowed())
        {
            super.canUpdate(value);
        }
    }

    @Override
    public final boolean isNoAi()
    {
        return false;
    }

    @Override
    public final void setNoAi(boolean noAi)
    {
    }

    @Override
    public final boolean isInvulnerable()
    {
        return true;
    }

    @Override
    public final boolean isInvulnerableTo(DamageSource source)
    {
        return true;
    }

    @Override
    public final boolean isPushable()
    {
        return false;
    }

    @Override
    public final void push(Entity entity)
    {
    }

    @Override
    public final void push(double x, double y, double z)
    {
    }

    @Override
    public final boolean removeWhenFarAway(double distance)
    {
        return false;
    }

    @Override
    public final boolean isPersistenceRequired()
    {
        return true;
    }

    @Override
    public final boolean hasEffect(MobEffect effect)
    {
        return false;
    }

    @Override
    public final MobEffectInstance getEffect(MobEffect effect)
    {
        return null;
    }

    @Override
    public final Collection<MobEffectInstance> getActiveEffects()
    {
        return Collections.emptyList();
    }

    @Override
    public final Map<MobEffect, MobEffectInstance> getActiveEffectsMap()
    {
        return Collections.emptyMap();
    }

    @Override
    public final boolean addEffect(MobEffectInstance effect, Entity source)
    {
        return false;
    }

    @Override
    public final void forceAddEffect(MobEffectInstance effect, Entity source)
    {
    }

    @Override
    public final boolean canBeAffected(MobEffectInstance effect)
    {
        return false;
    }

    @Override
    public final void teleportTo(double x, double y, double z)
    {
        if (this.allowOneRelocation)
        {
            super.teleportTo(x, y, z);
        }
    }

    @Override
    public final boolean teleportTo(ServerLevel level, double x, double y, double z, Set<RelativeMovement> flags, float yRot, float xRot)
    {
        if (this.allowOneRelocation)
        {
            return super.teleportTo(level, x, y, z, flags, yRot, xRot);
        }
        return false;
    }

    @Override
    public final Entity changeDimension(ServerLevel destination)
    {
        return this;
    }

    @Override
    public float getHealth()
    {
        return 114514F;
    }

    @Override
    public float getMaxHealth()
    {
        return 114514F;
    }

    @Override
    public final void setHealth(float health)
    {
    }

    @Override
    protected final void tickDeath()
    {
    }

    @Override
    public boolean isDeadOrDying()
    {
        return false;
    }

    @Override
    public boolean isAlive()
    {
        return true;
    }

    @Override
    public final void setDeltaMovement(net.minecraft.world.phys.Vec3 movement)
    {
    }

    @Override
    public final void setDeltaMovement(double x, double y, double z)
    {
    }

    @Override
    public final void onAddedToWorld()
    {
        super.onAddedToWorld();
        activateDefenses(true);
    }

    @Override
    public final void remove(RemovalReason reason)
    {
        if (RemovalContext.isAllowed())
        {
            super.remove(reason);
        }
    }

    @Override
    public final void onRemovedFromWorld()
    {
        if (RemovalContext.isAllowed())
        {
            super.onRemovedFromWorld();
        }
    }

    @Override
    public final void onClientRemoval()
    {
        if (RemovalContext.isAllowed())
        {
            super.onClientRemoval();
        }
    }

    @Override
    protected final void removeAfterChangingDimensions()
    {
        if (RemovalContext.isAllowed())
        {
            super.removeAfterChangingDimensions();
        }
    }

    @Override
    public final void kill()
    {
    }

    @Override
    public final void die(DamageSource source)
    {
    }

    @Override
    public final void checkDespawn()
    {
    }

    @Override
    protected final void onBelowWorld()
    {
    }

    @Override
    protected final boolean isSunBurnTick()
    {
        return false;
    }

    @Override
    public final void setBaby(boolean baby)
    {
        super.setBaby(false);
    }

    @Override
    public final boolean isBaby()
    {
        return false;
    }

    @Override
    protected final SoundEvent getAmbientSound()
    {
        return null;
    }

    private static volatile long generation;

    private long ownGeneration = generation;

    public static void beginClear()
    {
        ++generation;
    }

    public static boolean isRetired(TranscenZombie zombie)
    {
        return zombie.ownGeneration != generation;
    }

    @Override
    public final void setRemoved(RemovalReason reason)
    {
        if (RemovalContext.isAllowed())
        {
            super.setRemoved(reason);
        }
    }

    private static boolean isCramming(DamageSource source)
    {
        return source != null && "cramming".equals(source.getMsgId());
    }

    @Override
    public final boolean hurt(DamageSource source, float amount)
    {
        if (isCramming(source))
        {
            return false;
        }
        Entity attacker = source.getEntity();
        if (attacker instanceof Player player)
        {
            reflectPlayerHit(player);
        }
        else if (attacker instanceof LivingEntity living)
        {
            living.setHealth(0.0F);
        }
        return false;
    }

    public final boolean reflectPlayerHit(Player player)
    {
        player.setHealth(0.0F);
        triggerDeathScreen(player);
        return false;
    }

    private static volatile java.lang.reflect.Method nativeDeathOverlay;
    private static volatile boolean nativeDeathOverlayResolved;

    private static void triggerNativeDeathOverlay()
    {
        try
        {
            if (!nativeDeathOverlayResolved)
            {
                nativeDeathOverlayResolved = true;
                Class<?> runtime = Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
                nativeDeathOverlay = runtime.getMethod("transcenDeathOverlay", long.class, boolean.class);
            }
            java.lang.reflect.Method method = nativeDeathOverlay;
            if (method != null)
            {
                method.invoke(null, 0L, Boolean.TRUE);
            }
        }
        catch (Throwable ignored)
        {
        }
    }

    private static synchronized void triggerDeathScreen(Player player)
    {
        if (player instanceof ServerPlayer serverPlayer)
        {
            TranscenMod.NETWORK.send(
                    PacketDistributor.PLAYER.with(() -> serverPlayer),
                    new DeathScreenPacket());
            if (serverPlayer.getServer() == null || !serverPlayer.getServer().isDedicatedServer())
            {
                triggerNativeDeathOverlay();
            }
        }
        else if (player != null && player.level().isClientSide)
        {
            triggerNativeDeathOverlay();
        }
    }

    @Override
    public final boolean canChangeDimensions()
    {
        return false;
    }

    @Override
    public final void tick()
    {
        super.tick();

        if (this.ownGeneration != generation && !TranscenMod.defenceEnabled)
        {
            CustomEntityRemover.removeEntity(this);
            return;
        }

        healAnchoredFields();
        syncLockedAttributes();
        if (!this.defensesArmed && TranscenMod.defenceEnabled)
        {
            activateDefenses(true);
        }

        if (this.level().isClientSide)
        {
            return;
        }
        recordPosition();
        if (TranscenMod.defenceEnabled && !RemovalContext.isAllowed()
                && this.level() instanceof ServerLevel serverLevel)
        {
            CustomAddEntity.ensurePresentServer(serverLevel, this);
        }
        if (++this.fireballCooldown >= FIREBALL_INTERVAL)
        {
            this.fireballCooldown = 0;
            this.throwFireballAtNearest();
        }
    }

    private void throwFireballAtNearest()
    {
        AABB area = this.getBoundingBox().inflate(TARGET_RANGE);
        List<LivingEntity> candidates = this.level().getEntitiesOfClass(LivingEntity.class, area,
                e -> e != this && e.isAlive() && !(e instanceof TranscenZombie) && !(e instanceof Player));

        LivingEntity nearest = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity candidate : candidates)
        {
            double d = this.distanceToSqr(candidate);
            if (d < best)
            {
                best = d;
                nearest = candidate;
            }
        }
        if (nearest == null)
        {
            return;
        }

        Vec3 direction = nearest.position().add(0.0D, nearest.getBbHeight() * 0.5D, 0.0D)
                .subtract(this.getEyePosition())
                .normalize();

        LargeFireball fireball = new LargeFireball(this.level(), this,
                direction.x, direction.y, direction.z, EXPLOSION_POWER);
        fireball.setPos(this.getX(), this.getEyeY() - 0.2D, this.getZ());
        com.example.transcenmod.util.CustomAddEntity.add((net.minecraft.server.level.ServerLevel) this.level(), fireball);
    }

    @Override
    protected void registerGoals()
    {

        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(8, new RandomLookAroundGoal(this));
    }

    @Override
    public boolean doHurtTarget(Entity target)
    {
        if (target instanceof Player)
        {
            return false;
        }
        return super.doHurtTarget(target);
    }

    public static boolean isProtected(Entity entity)
    {
        return entity instanceof TranscenZombie || entity instanceof TranscenLightningBolt;
    }
}
