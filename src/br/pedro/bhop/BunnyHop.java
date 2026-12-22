package br.pedro.bhop;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.dependency.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.protocol.*;
import com.hypixel.hytale.protocol.packets.player.UpdateMovementSettings;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.player.*;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerInput;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSystems;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.system.PlayerVelocityInstructionSystem;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.modules.entity.component.PositionDataComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import br.pedro.bhop.Physics.Vec;

public final class BunnyHop extends JavaPlugin {
    private final ConcurrentHashMap<PlayerRef, Session> sessions = new ConcurrentHashMap<>();
    private PlayerSettings preferences;
    private Tuning tuning = Tuning.DEFAULT;

    public BunnyHop(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        preferences = new PlayerSettings(getDataDirectory());
        try {
            tuning = Tuning.load(getDataDirectory());
        } catch (IOException | IllegalArgumentException e) {
            getLogger().atWarning().withCause(e).log("Could not load physics.properties. Using default movement values.");
        }
        getCommandRegistry().registerCommand(new MenuCommand(false));
        getEntityStoreRegistry().registerSystem(new Movement());
        var events = getEventRegistry();
        events.registerGlobal(PlayerReadyEvent.class, this::restore);
        events.registerGlobal(PlayerInputActionEvent.Started.class, e -> key(e, true));
        events.registerGlobal(PlayerInputActionEvent.Completed.class, e -> key(e, false));
        events.registerGlobal(PlayerInputActionEvent.Canceled.class, e -> key(e, false));
        events.registerGlobal(RemovedPlayerFromWorldEvent.class, e -> {
            PlayerRef ref = e.getHolder().getComponent(PlayerRef.getComponentType());
            if (ref != null) disable(ref);
        });
        events.register(PlayerDisconnectEvent.class, e -> sessions.remove(e.getPlayerRef()));
    }

    private Options loadOptions(PlayerRef ref) {
        try {
            return preferences.load(ref.getUuid());
        } catch (IOException e) {
            getLogger().atWarning().withCause(e).log("Could not load BunnyHop preferences for %s", ref.getUuid());
            ref.sendMessage(Message.raw("BunnyHop could not load your preferences. Use /bhop to set them again."));
            return Options.DEFAULT;
        }
    }

    private void restore(PlayerReadyEvent event) {
        var entity = event.getPlayerRef();
        if (entity == null || !entity.isValid()) return;
        var store = entity.getStore();
        World world = store.getExternalData().getWorld();
        // Wait for the world to finish applying the player's movement defaults.
        world.execute(() -> {
            if (!entity.isValid()) return;
            var ref = store.getComponent(entity, PlayerRef.getComponentType());
            var player = store.getComponent(entity, Player.getComponentType());
            var manager = store.getComponent(entity, MovementManager.getComponentType());
            if (ref == null || player == null || manager == null || manager.getSettings() == null) return;
            Session current = sessions.get(ref);
            Options options = current == null ? loadOptions(ref) : current.options;
            applyOptions(world, player, ref, manager, options);
        });
    }

    private void key(PlayerInputActionEvent event, boolean down) {
        Session s = sessions.get(event.getPlayerRefComponent());
        if (s == null) return;
        String id = event.getActionId();
        switch (id) {
            case "BHop_Left" -> s.sideKey(-1, down);
            case "BHop_Right" -> s.sideKey(1, down);
            case "BHop_Forward" -> s.longitudinalKey(-1, down);
            case "BHop_Backward" -> s.longitudinalKey(1, down);
        }
    }

    private void disable(PlayerRef ref) {
        Session s = sessions.remove(ref);
        if (s == null || !s.options.enabled() || !ref.isValid()) return;
        s.manager.update(ref.getPacketHandler());
        if (s.options.meter()) s.player.getHudManager().removeCustomHud(ref, SpeedHud.KEY);
    }

    @Override protected void shutdown() {
        sessions.forEach((ref, s) -> s.world.execute(() -> disable(ref)));
    }

    private final class MenuCommand extends AbstractPlayerCommand {
        private final boolean status;
        MenuCommand(boolean status) {
            super(status ? "status" : "bhop", status ? "Show BunnyHop stats." : "Open BunnyHop settings.");
            this.status = status;
            requireNoPermission();
            if (!status) {
                addAliases("bunnyhop");
                addSubCommand(new MenuCommand(true));
            }
        }
        @Override protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> entity,
                                         PlayerRef ref, World world) {
            Session s = sessions.get(ref);
            if (status) {
                ctx.sendMessage(Message.raw(s == null || !s.options.enabled() ? "BunnyHop is off." : s.status()));
                return;
            }
            var manager = store.getComponent(entity, MovementManager.getComponentType());
            var player = store.getComponent(entity, Player.getComponentType());
            if (manager == null || player == null || manager.getSettings() == null) {
                ctx.sendMessage(Message.raw("Your character is still loading. Try again in a moment."));
                return;
            }
            if (s != null) s.releaseKeys();
            var page = new SettingsPage(ref, s == null ? loadOptions(ref) : s.options, selected -> {
                try {
                    preferences.save(ref.getUuid(), selected);
                } catch (IOException e) {
                    getLogger().atWarning().withCause(e).log("Could not save BunnyHop preferences for %s", ref.getUuid());
                    ref.sendMessage(Message.raw("BunnyHop settings applied for this session only. Could not save to disk."));
                }
                applyOptions(world, player, ref, manager, selected);
            });
            player.getPageManager().openCustomPage(entity, store, page);
        }
    }

    record Options(boolean enabled, boolean strafe, boolean meter) {
        static final Options DEFAULT = new Options(false, true, true);
    }

    private void applyOptions(World world, Player player, PlayerRef ref, MovementManager manager, Options next) {
        Session before = sessions.get(ref);
        Session after = new Session(world, player, ref, manager, next, tuning);
        if (before != null) after.peak = before.peak;
        boolean hadMeter = before != null && player.getHudManager().getCustomHud(SpeedHud.KEY) == before.hud;
        boolean showMeter = next.enabled() && next.meter();
        if (hadMeter && showMeter) after.hud = before.hud;
        sessions.put(ref, after);
        if (showMeter && !hadMeter) player.getHudManager().addCustomHud(ref, after.hud);
        if (hadMeter && !showMeter) player.getHudManager().removeCustomHud(ref, SpeedHud.KEY);
        if (next.enabled() && next.strafe()) {
            ref.getPacketHandler().writeNoCache(new UpdateMovementSettings(after.settings));
        } else if (before != null && before.options.enabled()) {
            manager.update(ref.getPacketHandler());
        }
    }

    static MovementSettings tune(MovementSettings original, Options options) {
        // Send a per-player copy. Keep the server's original available for restoration.
        MovementSettings m = new MovementSettings(original);
        if (!options.enabled() || !options.strafe()) return m;
        m.fallMomentumLoss = 0f;
        m.airDragMin = m.airDragMax = 1f;
        m.airFrictionMin = m.airFrictionMax = 0f;
        m.airControlMinMultiplier = m.airControlMaxMultiplier = 0f;
        m.comboAirSpeedMultiplier = 1f;
        m.strafeRunSpeedMultiplier = m.backwardRunSpeedMultiplier = m.forwardRunSpeedMultiplier;
        m.forwardSprintSpeedMultiplier = m.forwardRunSpeedMultiplier;
        return m;
    }

    private static final class Session extends Controller {
        final World world;
        final Player player;
        final MovementManager manager;
        SpeedHud hud;

        void surface(PositionDataComponent position) {
            material = 1;
            bouncy = false;
            if (position == null || position.getStandingOnBlockTypeId() <= 0) return;
            var block = BlockType.getAssetMap().getAsset(position.getStandingOnBlockTypeId());
            var movement = block == null ? null : block.getMovementSettings();
            if (movement == null) return;
            material = movement.getFriction() / .18f;
            bouncy = movement.isBouncy();
        }

        Session(World world, Player player, PlayerRef ref, MovementManager manager, Options options, Tuning tuning) {
            super(manager.getSettings(), options, tuning);
            this.world = world;
            this.player = player;
            this.manager = manager;
            hud = new SpeedHud(ref);
        }
    }

    static class Controller {
        final Options options;
        final MovementSettings settings;
        final Physics physics;
        final JumpStats stats = new JumpStats();
        boolean bouncy;
        double material = 1, positionY = Double.NaN;
        final double run;
        volatile boolean left, right, forward, backward;
        boolean localWish, haveYaw, sawLeftKey, sawRightKey, sawForwardKey, sawBackwardKey;
        Vec wish = Vec.ZERO;
        double lastYaw, wishYaw, inputAge, velocityAge;
        int peak, wishes, commands, keyTicks, leftTicks, rightTicks, forwardTicks, backwardTicks;

        Controller(MovementSettings original, Options options, Tuning tuning) {
            physics = new Physics(tuning);
            this.options = options;
            this.settings = tune(original, options);
            run = Math.max(.1, settings.baseSpeed * settings.forwardRunSpeedMultiplier);
        }

        void sideKey(int side, boolean down) {
            if (side < 0) {
                sawLeftKey = true;
                left = down;
            } else {
                sawRightKey = true;
                right = down;
            }
        }

        void longitudinalKey(int sign, boolean down) {
            if (sign < 0) {
                sawForwardKey = true;
                forward = down;
            } else {
                sawBackwardKey = true;
                backward = down;
            }
        }

        void releaseKeys() {
            physics.reset();
            forward = backward = left = right = false;
            wish = Vec.ZERO;
        }

        String status() {
            return "BunnyHop • Peak " + peak +
                    " u/s | Direction samples " + wishes + (localWish ? " (local)" : " (world)") +
                    " | Input ticks " + keyTicks + " | W/S " + forwardTicks + "/" + backwardTicks +
                    " | A/D " + leftTicks + "/" + rightTicks +
                    " | Impulses " + commands + stats.summary();
        }

        // Resolve each axis separately. A lateral event must never erase held W.
        // Only use recent client input for bindings which haven't reported a key.
        Vec localInput(boolean idle) {
            Vec sample = inputAge > .10 || (idle && inputAge > 0) ? Vec.ZERO
                    : (localWish ? wish : wish.rotate(-wishYaw)).unit();
            double x = (right ? 1 : 0) - (left ? 1 : 0);
            double z = (backward ? 1 : 0) - (forward ? 1 : 0);
            if (!left && !right && Math.abs(sample.x()) > .05 &&
                    !(sample.x() < 0 ? sawLeftKey : sawRightKey)) x = sample.x();
            // A slight yaw mismatch in a wish packet must not turn a held
            // side key into a full diagonal after the player releases W.
            double longitudinalThreshold = left || right ? .5 : .05;
            if (!forward && !backward && Math.abs(sample.z()) > longitudinalThreshold &&
                    !(sample.z() < 0 ? sawForwardKey : sawBackwardKey)) z = sample.z();
            if (left || right || forward || backward) {
                x = Math.signum(x);
                z = Math.signum(z);
            }
            return new Vec(x, z).unit();
        }

        int move(double dt, PlayerInput input, MovementStates states, double yaw, Velocity body) {
            var velocity = body.getClientVelocity();
            velocityAge += dt;
            inputAge += dt;
            // WishMovement.apply() is a no-op. Inspect the queue before the engine consumes it.
            for (var event : input.getMovementUpdateQueue()) {
                if (event instanceof PlayerInput.WishMovement w) {
                    wish = new Vec(w.getX(), w.getZ());
                    inputAge = 0;
                    wishes++;
                } else if (event instanceof PlayerInput.SetHead h) yaw = h.direction().yaw;
                else if (event instanceof PlayerInput.SetMovementStates st) states = st.movementStates();
                else if (event instanceof PlayerInput.SetClientVelocity c) {
                    velocity = c.getVelocity();
                    velocityAge = 0;
                }
            }
            if (inputAge == 0) wishYaw = yaw;
            Vec v = new Vec(velocity.x, velocity.z);
            if (velocityAge > .2) {
                var measured = body.getVelocity();
                v = new Vec(measured.x, measured.z);
                velocity = measured;
            }
            double turn = haveYaw ? Math.IEEEremainder(yaw - lastYaw, 2 * Math.PI) : 0;
            lastYaw = yaw;
            haveYaw = true;
            int speed = Physics.units(v, run);
            peak = Math.max(peak, speed);
            if (left || right || forward || backward) keyTicks++;
            if (left) leftTicks++;
            if (right) rightTicks++;
            if (forward) forwardTicks++;
            if (backward) backwardTicks++;
            // On a straight run, determine whether the wish sample is camera- or world-relative.
            if (states.onGround && inputAge < .1 && wish.length() > .1 && speed > 150) {
                double worldScore = wish.unit().dot(v.unit());
                double localScore = wish.unit().rotate(yaw).dot(v.unit());
                if (Math.max(worldScore, localScore) > .95 && Math.abs(worldScore - localScore) > .2)
                    localWish = localScore > worldScore;
            }
            Vec local = localInput(states.horizontalIdle);
            Vec direction = local.rotate(yaw);

            boolean allowed = !(states.flying || states.gliding || states.mantling || states.climbing ||
                    states.swimming || states.inFluid || states.rolling || states.sliding || states.sitting ||
                    states.sleeping || states.mounting || states.passenger || states.crouching ||
                    states.forcedCrouching || input.getMountId() > 0);
            boolean jumpInProgress = states.jumping;
            if (states.onGround && !jumpInProgress) {
                for (var instruction : body.getInstructions()) {
                    if (instruction.getVelocity().y > 0) { jumpInProgress = true; break; }
                }
            }
            boolean active = allowed && !bouncy && options.enabled() && options.strafe();
            stats.sample(active, states.onGround, velocity.y, positionY, speed, dt);
            int side = Math.abs(local.x()) > .999 ? (int)Math.signum(local.x()) : 0;
            Vec d = physics.tick(dt, run, v, velocity.y, direction, turn, states.onGround,
                    active, jumpInProgress, material, !states.walking && velocityAge == 0, side);
            if (d.length() > .0001) {
                var config = new VelocityConfig();
                config.setAirResistance(1f);
                config.setAirResistanceMax(1f);
                config.setGroundResistance(.82f);
                body.addInstruction(new org.joml.Vector3d(d.x(), 0, d.z()), config, ChangeVelocityType.Add);
                commands++;
            }
            return speed;
        }
    }

    public final class Movement extends EntityTickingSystem<EntityStore> {
        private final Query<EntityStore> query = Query.and(PlayerRef.getComponentType(), PlayerInput.getComponentType(),
                MovementStatesComponent.getComponentType(), HeadRotation.getComponentType(), Velocity.getComponentType(),
                TransformComponent.getComponentType());
        @Override public Query<EntityStore> getQuery() { return query; }
        @Override public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.BEFORE, PlayerSystems.ProcessPlayerInput.class),
                    new SystemDependency<>(Order.BEFORE, PlayerVelocityInstructionSystem.class));
        }
        @Override public void tick(float dt, int i, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                    CommandBuffer<EntityStore> buffer) {
            if (sessions.isEmpty()) return;
            var ref = chunk.getComponent(i, PlayerRef.getComponentType());
            Session s = sessions.get(ref);
            if (s == null || !s.options.enabled()) return;
            var position = PositionDataComponent.getComponentType();
            s.surface(chunk.getArchetype().contains(position) ? chunk.getComponent(i, position) : null);
            s.positionY = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition().y;
            int speed = s.move(dt, chunk.getComponent(i, PlayerInput.getComponentType()),
                    chunk.getComponent(i, MovementStatesComponent.getComponentType()).getMovementStates(),
                    chunk.getComponent(i, HeadRotation.getComponentType()).getRotation().yaw(),
                    chunk.getComponent(i, Velocity.getComponentType()));
            if (s.options.meter()) s.hud.display(dt, speed);
        }
    }
}
