package br.pedro.bhop;

import br.pedro.bhop.Physics.Vec;
import br.pedro.bhop.BunnyHop.Options;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import org.bson.BsonDocument;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerInput;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;

public final class Check {
    static final double RUN = 5.5, DT = 1.0/30;
    static final Vec FORWARD = new Vec(0,-RUN), RIGHT = new Vec(1,0);

    static Vec air(Vec v, Vec wish, double turn, double dt, double run) {
        return v.plus(new Physics(Tuning.DEFAULT).tick(dt, run, v, -1, wish, turn,
                false, true, false, 1, false, 0));
    }

    static void testController(MovementSettings settings) {
        settings.baseSpeed = (float)RUN;
        settings.jumpForce = 11.8f;
        var controller = new BunnyHop.Controller(settings, new Options(true, true, true), Tuning.DEFAULT);
        var input = new PlayerInput();
        var states = new MovementStates();
        var body = new Velocity();
        var queue = body.getInstructions();
        input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(0, -3, -RUN)));
        input.queue(new PlayerInput.WishMovement(1, 0, 0));
        int speed = controller.move(DT, input, states, 0, body);
        assert speed == 250 && queue.size() == 1;
        assert queue.getFirst().getVelocity().y == 0;
        assert Math.abs(queue.getFirst().getVelocity().x - .66) < .0001;
        assert input.getMovementUpdateQueue().size() == 2;
        queue.clear();
        input.getMovementUpdateQueue().clear();
        states.onGround = true;
        body.setClient(0, 0, -RUN);
        for (int t=0; t<30; t++) controller.move(DT, input, states, 0, body);
        assert queue.isEmpty() : "Idle player received velocity";
        // Input can arrive before the client's first native jump update.
        for (int t=0; t<5; t++) controller.move(DT, input, states, 0, body);
        assert queue.isEmpty() : "Extra lift on first press after standing still: " + queue.getFirst().getVelocity().y;
        states.onGround = false;
        for (int t=0; t<16; t++) {
            input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(0, t < 5 ? 6 : -4, -RUN)));
            controller.move(DT, input, states, 0, body);
            input.getMovementUpdateQueue().clear();
        }
        assert queue.isEmpty();
        states.onGround = true;
        for (int t=0; t<5; t++) controller.move(DT, input, states, 0, body);
        assert queue.isEmpty() : "Unexpected assisted jump";
        queue.clear();
        states.onGround = false;
        states.flying = true;
        controller.right = true;
        controller.move(DT, input, states, 0, body);
        assert queue.isEmpty();
        states.flying = false;
        controller.move(DT, input, states, 0, body);
        assert queue.size() == 1 && queue.getFirst().getVelocity().x > 0;
        queue.clear();
        states.onGround = true;
        for (int t=0; t<30; t++) controller.move(DT, input, states, 0, body);
        assert queue.isEmpty() : "No jumps after release";
        for (var off : new Options[]{Options.DEFAULT, new Options(true, false, true)}) {
            var meter = new BunnyHop.Controller(settings, off, Tuning.DEFAULT);
            meter.right = true;
            for (int t=0; t<30; t++) meter.move(DT, input, states, 0, body);
            states.onGround = false;
            meter.move(DT, input, states, 0, body);
            assert queue.isEmpty() : "Disabled options applied";
            states.onGround = true;
        }
        System.out.println("OK: Hytale PlayerInput -> Controller -> Velocity.Add");
    }

    static void testDiagonal(MovementSettings settings) {
        for (int side : new int[]{0, -1, 1}) {
            var c = new BunnyHop.Controller(settings, new Options(true, true, true), Tuning.DEFAULT);
            if (side != 0) c.sideKey(side, true);
            var input = new PlayerInput();
            var body = new Velocity();
            var states = new MovementStates();
            for (int t = 0; t < 12; t++) {
                double yaw = -side * .025 * t;
                var wish = new Vec(side, -1).unit().rotate(yaw);
                input.queue(new PlayerInput.WishMovement(wish.x(), 0, wish.z()));
                input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(0, 3, -RUN)));
                c.move(DT, input, states, yaw, body);
                assert body.getInstructions().isEmpty() : "Free acceleration holding W and side=" + side;
                input.getMovementUpdateQueue().clear();
            }
        }
    }

    static void testForwardLimit(MovementSettings settings) {
        for (int side : new int[]{0, -1, 1}) {
            for (int rate : new int[]{20, 30, 60, 120}) {
                var c = new BunnyHop.Controller(settings, new Options(true, true, true), Tuning.DEFAULT);
                c.longitudinalKey(-1, true);
                if (side != 0) c.sideKey(side, true);
                var input = new PlayerInput();
                var body = new Velocity();
                var states = new MovementStates();
                var v = FORWARD;
                for (int t=0; t<rate*2; t++) {
                    double yaw = Math.toRadians(30) * Math.sin(t * 2 * Math.PI / rate);
                    // Missing or incorrect direction samples cannot override the W key.
                    if (t % 3 == 0) input.queue(new PlayerInput.WishMovement(side, 0, 0));
                    input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(v.x(), -3, v.z())));
                    c.move(1.0 / rate, input, states, yaw, body);
                    double prior = v.length();
                    for (var impulse : body.getInstructions()) {
                        var delta = impulse.getVelocity();
                        assert delta.y == 0;
                        v = v.plus(new Vec(delta.x, delta.z));
                    }
                    assert v.length() <= prior + 1e-8 : "Gained speed while holding W";
                    body.getInstructions().clear();
                    input.getMovementUpdateQueue().clear();
                }
                states.onGround = true;
                body.setClient(0, 0, -RUN * .85);
                for (int i=0; i<Math.ceil(rate*.075); i++) c.move(1.0/rate, input, states, 0, body);
                assert body.getInstructions().isEmpty() : "Unexpected lift or free boost on landing";
            }
        }
        for (int side : new int[]{-1, 1}) {
            var c = new BunnyHop.Controller(settings, new Options(true, true, true), Tuning.DEFAULT);
            c.longitudinalKey(-1, true);
            c.sideKey(side, true);
            var input = new PlayerInput();
            var body = new Velocity();
            body.setClient(0, -3, -RUN);
            var states = new MovementStates();
            c.move(DT, input, states, 0, body);
            assert body.getInstructions().isEmpty();
            c.longitudinalKey(-1, false);
            c.move(DT, input, states, -side * .07, body);
            assert body.getInstructions().getFirst().getVelocity().x * side > 0;
        }
        System.out.println("OK: No free W, W+A or W+D boost in +/-30 degree turns at 20/30/60/120 Hz. Release W restores strafing.");
    }

    static void testStyles(MovementSettings settings) {
        // Same world-space wish vector, different camera and key combinations.
        // AutoHop, Sideways, Half-Sideways and Surf HSW.
        for (int side : new int[]{-1, 1}) {
            Vec reference = simulateStrafe(settings, side, true);
            for (int style = 1; style <= 3; style++) {
                var c = new BunnyHop.Controller(settings, new Options(true, true, false), Tuning.DEFAULT);
                double angle = switch (style) {
                    case 1 -> Math.PI / 2;
                    case 2 -> -side * Math.PI / 4;
                    default -> Math.PI / 4;
                };
                c.longitudinalKey(style == 2 ? -1 : side, true);
                if (style != 1) c.sideKey(side, true);
                var input = new PlayerInput();
                var states = new MovementStates();
                var body = new Velocity();
                Vec v = FORWARD;
                for (int t=0; t<15; t++) {
                    input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(v.x(), -2, v.z())));
                    c.move(DT, input, states, angle - side*.10*t, body);
                    for (var impulse : body.getInstructions()) {
                        var d = impulse.getVelocity();
                        v = v.plus(new Vec(d.x, d.z));
                    }
                    body.getInstructions().clear();
                    input.getMovementUpdateQueue().clear();
                }
                assert v.minus(reference).length() < 1e-5 : "style " + style + " side " + side;
            }
        }
        System.out.println("OK: equivalent camera-relative inputs for AutoHop, Sideways, HSW and Surf HSW");
    }

    static void testSideInput(MovementSettings settings) {
        for (double yaw : new double[]{0, Math.PI / 2, -Math.PI / 2, Math.PI, .78}) {
            for (int side : new int[]{-1, 1}) {
                var c = new BunnyHop.Controller(settings, new Options(true, true, false), Tuning.DEFAULT);
                c.longitudinalKey(-1, true);
                c.longitudinalKey(-1, false); // A stale diagonal after releasing W.
                c.sideKey(side, true);
                var input = new PlayerInput();
                var body = new Velocity();
                var states = new MovementStates();
                Vec forward = FORWARD.rotate(yaw);
                Vec right = RIGHT.rotate(yaw);
                Vec diagonal = right.scale(side).plus(forward.unit());
                input.queue(new PlayerInput.WishMovement(diagonal.x(), 0, diagonal.z()));
                input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(forward.x(), -2, forward.z())));
                c.move(DT, input, states, yaw, body);
                assert !body.getInstructions().isEmpty() : "Diagonal sample masked lateral input at yaw " + yaw;
                var d = body.getInstructions().getFirst().getVelocity();
                assert d.y == 0 && Math.abs(new Vec(d.x, d.z).dot(right) * side - .66) < 1e-5;
                input.getMovementUpdateQueue().clear();
                body.getInstructions().clear();
                c.sideKey(side, false);
                c.sideKey(-side, true);
                c.move(DT, input, states, yaw, body);
                var reverse = body.getInstructions().getFirst().getVelocity();
                assert new Vec(reverse.x, reverse.z).dot(right) * side < 0;
                c.sideKey(side, true);
                body.getInstructions().clear();
                c.move(DT, input, states, yaw, body);
                assert body.getInstructions().isEmpty();
            }
        }
        System.out.println("OK: mirrored A/D, immediate reversal and opposite keys at five camera angles");
    }

    static Vec simulateStrafe(MovementSettings settings, int side, boolean keyboard) {
        var c = new BunnyHop.Controller(settings, new Options(true, true, false), Tuning.DEFAULT);
        var input = new PlayerInput();
        var body = new Velocity();
        var states = new MovementStates();
        Vec velocity = FORWARD;
        double yaw = 0;
        if (keyboard) c.sideKey(side, true);
        for (int t=0; t<15; t++) {
            if (!keyboard) {
                var sideWish = new Vec(side, 0).rotate(yaw);
                input.queue(new PlayerInput.WishMovement(sideWish.x(), 0, sideWish.z()));
            }
            input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(velocity.x(), -2, velocity.z())));
            c.move(DT, input, states, yaw, body);
            for (var impulse : body.getInstructions()) {
                var d = impulse.getVelocity();
                assert d.y == 0;
                velocity = velocity.plus(new Vec(d.x, d.z));
            }
            body.getInstructions().clear();
            input.getMovementUpdateQueue().clear();
            yaw -= side * .10;
        }
        if (keyboard) c.sideKey(side, false);
        else states.horizontalIdle = true;
        c.move(DT, input, states, yaw, body);
        assert body.getInstructions().isEmpty();
        return velocity;
    }

    static void testSteering(MovementSettings settings) {
        Vec a = simulateStrafe(settings, -1, true);
        Vec d = simulateStrafe(settings, 1, true);
        assert a.x() < 0 && d.x() > 0 && Math.abs(a.x() + d.x()) < 1e-6;
        assert Math.abs(a.z() - d.z()) < 1e-6 && d.length() > RUN;
        assert a.minus(simulateStrafe(settings, -1, false)).length() < .0001;
        assert d.minus(simulateStrafe(settings, 1, false)).length() < .0001;
        Vec atLimit = FORWARD.scale(4);
        Vec steered = air(atLimit, RIGHT, 0, DT, RUN);
        assert steered.x() > 0 && Math.abs(steered.length() - atLimit.length()) < 1e-6;
        System.out.println("Half-second A/D turns, direct and fallback input: " + Physics.units(a,RUN)
                + " / " + Physics.units(d,RUN) + " u/s");
    }

    static void testPreferences() throws java.io.IOException {
        var root = java.nio.file.Files.createTempDirectory("bhop-test-");
        var first = java.util.UUID.randomUUID();
        var second = java.util.UUID.randomUUID();
        try {
            var prefs = new PlayerSettings(root);
            assert prefs.load(first).equals(Options.DEFAULT);
            var other = new Options(true, false, true);
            prefs.save(second, other);
            java.nio.file.Files.writeString(root.resolve("players").resolve(first + ".properties"),
                    "enabled=true\nauto=false\nstrafe=false\nmeter=true\n");
            assert prefs.load(first).equals(other) : "Lost pre-scroll preferences";
            java.nio.file.Files.writeString(root.resolve("players").resolve(first + ".properties"),
                    "enabled=true\nauto=true\nstrafe=true\nmeter=false\nscroll=true\nscrollDirection=DOWN\n");
            assert prefs.load(first).equals(new Options(true,true,false));
            for (int i = 0; i < 8; i++) {
                var o = new Options((i&1)!=0, (i&2)!=0, (i&4)!=0);
                prefs.save(first, o);
                var reloaded = new PlayerSettings(root);
                assert reloaded.load(first).equals(o);
                assert reloaded.load(second).equals(other);
            }
            System.out.println("OK: migrated 0.4.1/0.5.0 and saved all 8 settings combinations and reloaded independent player profiles");
        } finally {
            for (var id : new java.util.UUID[]{first, second})
                java.nio.file.Files.deleteIfExists(root.resolve("players").resolve(id + ".properties"));
            java.nio.file.Files.deleteIfExists(root.resolve("players"));
            java.nio.file.Files.deleteIfExists(root);
        }
    }

    static void testLandings() {
        for (Vec impact : new Vec[]{FORWARD.scale(.85), Vec.ZERO, RIGHT, FORWARD.scale(.7)}) {
            var p = new Physics(Tuning.DEFAULT);
            p.tick(DT,RUN,FORWARD,-3,Vec.ZERO,0,false,true,false,1,true,0);
            for (int i=0; i<2; i++) {
                Vec ground = p.tick(DT,RUN,impact,0,Vec.ZERO,0,true,true,false,1,true,0);
                assert ground.length() == 0;
            }
            Vec out = p.tick(DT,RUN,impact,8,Vec.ZERO,0,false,true,true,1,true,0);
            if (impact.equals(FORWARD.scale(.85))) assert impact.plus(out).minus(FORWARD).length() < 1e-6;
            else assert out.length() == 0 : "Restored wall impact";
            assert p.tick(DT,RUN,impact,7,Vec.ZERO,0,false,true,true,1,true,0).length() == 0;
        }
    }

    static void testTolerance() {
        for (int sign : new int[]{-1,1}) {
            double oldLimit = Math.asin((sign < 0 ? 18.75 : 30) / 250);
            for (double factor : new double[]{1.01,1.19,1.201,1.3}) {
                Vec wish = RIGHT.rotate(sign * oldLimit * factor);
                Vec assisted = air(FORWARD, wish, -.02, .015, RUN);
                assert (assisted.length() > RUN + 1e-8) == (factor < 1.2) : factor;
                assert assisted.length() >= RUN - 1e-8;
                assert air(FORWARD, wish, .02, .015, RUN).length() <= RUN + 1e-8;
            }
        }
        System.out.println("OK: 20% wider angular gain window on both edges, only during matched turns");
    }

    static void testCurves(MovementSettings settings) {
        int trials = 0;
        for (int hz : new int[]{20,30,60,66,120,144}) for (int side : new int[]{-1,1}) {
            for (double start : new double[]{250,320,400,600}) for (double rate : new double[]{3,5,6,8,10,12}) {
                var c = new BunnyHop.Controller(settings, new Options(true,true,true), Tuning.DEFAULT);
                var body = new Velocity();
                var states = new MovementStates();
                var input = new PlayerInput();
                c.sideKey(side,true);
                Vec v = FORWARD.scale(start/250);
                double dt = 1.0/hz;
                states.onGround = true;
                c.move(dt,input,states,0,body);
                states.onGround = false;
                for (int i=1; i<=.7375*hz; i++) {
                    double yaw = Math.IEEEremainder(-side*rate*dt*i,2*Math.PI);
                    input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(v.x(),11.8-32*dt*i,v.z())));
                    c.move(dt,input,states,yaw,body);
                    double previous = v.length();
                    for (var instruction : body.getInstructions()) {
                        var d = instruction.getVelocity();
                        assert d.y == 0;
                        v = v.plus(new Vec(d.x,d.z));
                    }
                    assert v.length() >= previous-1e-7 : hz + " Hz side=" + side + " rate=" + rate + " t=" + dt*i;
                    input.getMovementUpdateQueue().clear();
                    body.getInstructions().clear();
                }
                assert v.minus(FORWARD.scale(start/250)).length() > .01 : "No steering";
                trials++;
            }
        }
        System.out.println("OK: " + trials + " sustained A/D turns, 250-600 u/s, 20-144 Hz, no loss or vertical impulse");
    }

    static void testClientDrag(MovementSettings settings) {
        for (int side : new int[]{-1, 1}) {
            for (int contacts : new int[]{0, 1, 2, 3}) {
                var c = new BunnyHop.Controller(settings, new Options(true,true,true), Tuning.DEFAULT);
                var body = new Velocity();
                var input = new PlayerInput();
                var states = new MovementStates();
                c.sideKey(side, true);
                Vec v = FORWARD.scale(1.3);
                double yaw = 0;
                for (int hop=0; hop<5; hop++) {
                    for (int frame=0; frame<22+contacts; frame++) {
                        states.onGround = frame >= 22;
                        double vy = states.onGround ? 0 : 11.8-32*DT*frame;
                        double before = v.length();
                        if (frame % 4 == 0) yaw -= side * .23;
                        // Client drag during flight, plus a one-frame loss on contact
                        // or on the first rising packet if no ground packet was sent.
                        boolean impact = contacts == 0 ? hop > 0 && frame == 0 : frame == 22;
                        if (impact) v = v.scale(.82);
                        else if (frame >= 8 && frame <= 10) v = v.scale(.96 + .005 * (frame-8));
                        input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(v.x(),vy,v.z())));
                        c.move(DT,input,states,yaw,body);
                        for (var instruction : body.getInstructions()) {
                            var d = instruction.getVelocity();
                            assert d.y == 0;
                            v = v.plus(new Vec(d.x,d.z));
                        }
                        assert v.length() >= before - .0002 : "side=" + side + " contacts=" + contacts + " frame=" + frame;
                        input.getMovementUpdateQueue().clear();
                        body.getInstructions().clear();
                    }
                }
            }
        }
        System.out.println("OK: client drag, intermittent yaw, repeated native hops and skipped landing packets on A/D");
    }

    static void testRepeatedTouchdowns(MovementSettings settings) {
        for (int side : new int[]{-1, 1}) {
            var c = new BunnyHop.Controller(settings, new Options(true,true,true), Tuning.DEFAULT);
            var body = new Velocity();
            var input = new PlayerInput();
            var states = new MovementStates();
            c.sideKey(side,true);
            Vec v = FORWARD.scale(1.25);
            double yaw = 0;
            for (int hop=1; hop<=12; hop++) {
                int contacts = hop % 5;
                double entry = 0;
                for (int t=-6; t<=contacts+4; t++) {
                    states.onGround = t >= 0 && t < contacts;
                    states.walking = states.onGround && hop % 2 == 0;
                    c.positionY = states.onGround ? 0 : 1;
                    double vy = t < 0 ? -7 : states.onGround ? 0 : 8;
                    yaw -= side * .075;
                    if (t == 0) {
                        entry = v.length();
                        v = v.scale(hop == 1 ? .82 : .82 * .82);
                        Vec sample = new Vec(side,.15).rotate(yaw);
                        input.queue(new PlayerInput.WishMovement(sample.x(),0,sample.z()));
                    }
                    input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(v.x(),vy,v.z())));
                    c.move(DT,input,states,yaw,body);
                    for (var instruction : body.getInstructions()) {
                        var d = instruction.getVelocity();
                        assert d.y == 0;
                        // A ground impulse may be consumed by native friction before takeoff.
                        if (!states.onGround) v = v.plus(new Vec(d.x,d.z));
                    }
                    body.getInstructions().clear();
                    input.getMovementUpdateQueue().clear();
                }
                assert v.length() >= entry - .001 : "hop=" + hop + " side=" + side +
                        " entry=" + entry + " exit=" + v.length();
                assert c.status().contains("Landing (in/min/out)");
            }
        }
        System.out.println("OK: 12 consecutive landings per side with delayed takeoff and compound drag");
    }

    static void testFixedSteps() {
        // Independent reference in u/s at 15 ms, starting at 250 u/s.
        Vec expected = new Vec(250, 0);
        for (int step = 1; step <= 66; step++) {
            double angle = 3 * .015 * step;
            double bearing = Math.atan2(expected.z(),expected.x());
            double assisted = bearing + (angle - bearing)/1.20;
            Vec corrected = new Vec(-Math.sin(assisted),Math.cos(assisted));
            double amount = Math.clamp(30 - expected.dot(corrected), 0, 10 * 250 * .015);
            expected = expected.plus(corrected.scale(amount));
        }
        for (int hz : new int[]{20, 30, 60, 66, 120, 144}) {
            Physics p = new Physics(Tuning.DEFAULT);
            Vec v = new Vec(RUN, 0);
            for (int i = 1; i <= hz; i++) {
                double angle = 3.0 * i / hz;
                Vec wish = new Vec(-Math.sin(angle), Math.cos(angle));
                var step = p.tick(1.0/hz, RUN, v, -1, wish, -3.0/hz,
                        false, true, false, 1, false, 0);
                v = v.plus(step);
            }
            assert v.scale(250/RUN).minus(expected).length() < 1e-7 : hz + " Hz";
        }
        int matches = 0;
        for (int speed : new int[]{125,250,400,800}) {
            for (int deg=0; deg<360; deg++) {
                for (double vy : new double[]{-2, 4, 7}) {
                    double a = Math.toRadians(deg);
                    Vec wish = new Vec(Math.cos(a), Math.sin(a));
                    Vec start = new Vec(speed, 0);
                    double budget = vy == 4 ? 9.375 : 37.5;
                    Vec ref = start.plus(wish.scale(Math.clamp(30 - speed*Math.cos(a), 0, budget)));
                    var step = new Physics(Tuning.DEFAULT).tick(.015, RUN, start.scale(RUN/250), vy,
                            wish, 0, false, true, false, 1, false, 0);
                    assert start.plus(step.scale(250/RUN)).minus(ref).length() < 1e-7;
                    matches++;
                }
            }
        }
        System.out.printf(java.util.Locale.ROOT, "OK: %d one-step vectors and %.3f u/s after 1 s at 20/30/60/66/120/144 Hz%n",
                matches, expected.length());
    }

    static double groundSpeed(double speed, double surface, Vec dir, Tuning tuning) {
        var p = new Physics(tuning);
        Vec v = FORWARD.scale(speed/250);
        for (int i=0; i<2; i++) {
            var result = p.tick(.015, RUN, v, 0, dir, 0, true, true, false, surface, true, 0);
            v = v.plus(result);
        }
        return v.length() * 250 / RUN;
    }

    static void testGroundAndTuning() throws java.io.IOException {
        assert Math.abs(groundSpeed(250, 1, Vec.ZERO, Tuning.DEFAULT) - 235) < 1e-6;
        assert Math.abs(groundSpeed(250, .5, Vec.ZERO, Tuning.DEFAULT) - 242.5) < 1e-6;
        assert Math.abs(groundSpeed(50, 1, Vec.ZERO, Tuning.DEFAULT) - 45.5) < 1e-6;
        assert Math.abs(groundSpeed(100, 1, FORWARD, Tuning.DEFAULT) - 112.75) < 1e-6;
        assert Math.abs(groundSpeed(249, 1, FORWARD, Tuning.DEFAULT) - 250) < 1e-6;
        var root = java.nio.file.Files.createTempDirectory("bhop-config-");
        var file = root.resolve("physics.properties");
        try {
            assert Tuning.load(root).equals(Tuning.DEFAULT);
            assert Tuning.load(root).equals(Tuning.DEFAULT);
            java.nio.file.Files.writeString(file, "sv_friction=2\nsv_airaccelerate=2\n");
            var custom = Tuning.load(root);
            assert Math.abs(groundSpeed(250, 1, Vec.ZERO, custom) - 242.5) < 1e-6;
            var step = new Physics(custom).tick(.015, RUN, FORWARD, -3, RIGHT, 0,
                    false, true, false, 1, false, 0);
            assert Math.abs(step.x() * 250 / RUN - 7.5) < 1e-6;
            java.nio.file.Files.writeString(file, "sv_friction=NaN\n");
            try { Tuning.load(root); throw new AssertionError("Invalid tuning accepted"); }
            catch (IllegalArgumentException expected) { }
        } finally {
            java.nio.file.Files.deleteIfExists(file);
            java.nio.file.Files.deleteIfExists(root);
        }
        System.out.println("OK: ground acceleration, stop speed, material friction and physics.properties");
    }

    static void testHeight(MovementSettings original) {
        original.variableJumpFallForce = 35;
        original.fallJumpForce = 7;
        for (var o : new Options[]{new Options(true,true,true), new Options(true,false,true), Options.DEFAULT}) {
            var c = new BunnyHop.Controller(original, o, Tuning.DEFAULT);
            var states = new MovementStates();
            var input = new PlayerInput();
            var body = new Velocity();
            for (double speed : new double[]{249, 250, 250.4, 250.6, 251, 350, 250}) {
                double z = -RUN*speed/250;
                states.onGround = false;
                for (int i=0; i<10; i++) {
                    input.getMovementUpdateQueue().clear();
                    input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(0, i<3 ? 7 : -4, z)));
                    c.move(DT, input, states, 0, body);
                }
                assert body.getInstructions().isEmpty();
                states.onGround = true;
                input.getMovementUpdateQueue().clear();
                input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(0, 0, z)));
                for (int i=0; i<3; i++) c.move(DT, input, states, 0, body);
                assert c.settings.variableJumpFallForce == 35;
                assert c.settings.jumpForce == 11.8f;
                assert c.settings.fallJumpForce == 7;
                for (var impulse : body.getInstructions()) assert impulse.getVelocity().y == 0;
                body.getInstructions().clear();
            }
            input.getMovementUpdateQueue().clear();
            input.queue(new PlayerInput.SetClientVelocity(new org.joml.Vector3d(0, 0, -RUN*2)));
            states.swimming = true;
            c.move(DT, input, states, 0, body);
            assert c.settings.jumpForce == 11.8f;
        }
        var stats = new JumpStats();
        stats.sample(true, true, 0, 100, 275, DT);
        double launch = 11.8;
        for (int i=1; i<=22; i++) {
            double t = DT*i;
            stats.sample(true, false, launch-32*t, 100+launch*t-16*t*t, 280, DT);
        }
        stats.sample(true, true, 0, 100, 250, DT);
        assert stats.summary().contains("275 u/s, 2.18 blocks, 0.733 s") : stats.summary();
        System.out.println("OK: native launch height at all speeds, release force, meter only and jump stats");
    }

    static void testPage() {
        var ui = new UICommandBuilder();
        var events = new UIEventBuilder();
        SettingsPage.populate(ui, events, Options.DEFAULT);
        assert ui.getCommands().length == 4;
        assert events.getEvents().length == 2;
        var data = BsonDocument.parse(events.getEvents()[0].data);
        for (String field : new String[]{"Enabled", "Strafe", "Meter"}) {
            assert data.getString("@" + field).getValue().equals("#" + field + ".Value");
        }
        for (int i = 0; i < 8; i++) {
            var options = new Options((i&1)!=0, (i&2)!=0, (i&4)!=0);
            data.put("@Enabled", org.bson.BsonBoolean.valueOf(options.enabled()));
            data.put("@Strafe", org.bson.BsonBoolean.valueOf(options.strafe()));
            data.put("@Meter", org.bson.BsonBoolean.valueOf(options.meter()));
            var form = SettingsPage.Form.CODEC.decode(data);
            assert form.action.equals("Apply") && form.options().equals(options);
        }
        assert SettingsPage.Form.CODEC.decode(BsonDocument.parse(events.getEvents()[1].data)).action.equals("Cancel");
        System.out.println("OK: settings page and 8 checkbox combinations");
    }

    public static void main(String[] args) throws java.io.IOException {
        assert Physics.units(FORWARD, RUN) == 250;
        assert Physics.color(249).equals("#ff5656");
        assert Physics.color(250).equals("#ffffff");
        assert Physics.color(251).equals("#50f587");
        assert air(FORWARD, FORWARD, 0, DT, RUN).equals(FORWARD);
        assert air(FORWARD, Vec.ZERO, 0, DT, RUN).equals(FORWARD);

        var first = air(FORWARD, RIGHT, 0, DT, RUN);
        assert Math.abs(first.x() - RUN * .12) < 1e-6;
        assert air(first, RIGHT, 0, DT, RUN).equals(first);
        assert air(first, RIGHT.scale(-1), 0, DT, RUN).length() <= first.length();
        Vec v = FORWARD;
        double yaw = 0;
        for (int i=0; i<15; i++) {
            yaw -= .10;
            v = air(v, RIGHT.rotate(yaw), -.10, DT, RUN);
        }
        int speed = Physics.units(v, RUN);
        assert speed > 250 && speed < 450 : speed;
        System.out.println("0.5 s strafe / fixed W: " + speed + " / 250 u/s");
        for (int i=0; i<2000; i++)
            v = air(v, v.rotate(Math.PI/2), 0, DT, RUN);
        assert Physics.units(v, RUN) == 1000;

        var original = new MovementSettings();
        original.airDragMax = .995f;
        original.forwardRunSpeedMultiplier = 1f;
        var tuned = BunnyHop.tune(original, new Options(true, true, true));
        assert tuned.airDragMax == 1 && original.airDragMax == .995f;
        assert tuned.strafeRunSpeedMultiplier == 1;
        testController(original);
        testDiagonal(original);
        testForwardLimit(original);
        testPreferences();
        testSideInput(original);
        testSteering(original);
        testStyles(original);
        testLandings();
        testFixedSteps();
        testGroundAndTuning();
        testHeight(original);
        testCurves(original);
        testClientDrag(original);
        testRepeatedTouchdowns(original);
        testTolerance();
        testPage();
        var ui = new UICommandBuilder();
        ui.append("Hud/BHopMeter.ui").set("#BHopSpeed.Style.TextColor", Physics.color(speed));
        assert ui.getCommands().length == 2;
        System.out.println("OK: air, cap, carry, native jump, pause, settings, HUD");
    }
}
