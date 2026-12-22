package br.pedro.bhop;

/** Horizontal math in blocks and seconds. Y is controlled by Hytale. */
final class Physics {
    static final int RUN = 250;
    static final double STEP = .015;
    // Map the SDK's late-ascent threshold by matching vertical time scales.
    static final double SLOW_RISE = 140 * com.hypixel.hytale.server.core.modules.physics.util.PhysicsConstants.GRAVITY_ACCELERATION / 800;
    static final double ANGLE_TOLERANCE = 1.20;
    private final Tuning tuning;

    Physics(Tuning tuning) { this.tuning = tuning; }

    record Vec(double x, double z) {
        static final Vec ZERO = new Vec(0, 0);
        double length() { return Math.hypot(x, z); }
        Vec plus(Vec v) { return new Vec(x + v.x, z + v.z); }
        Vec minus(Vec v) { return new Vec(x - v.x, z - v.z); }
        double cross(Vec v) { return x * v.z - z * v.x; }
        double dot(Vec v) { return x * v.x + z * v.z; }
        Vec scale(double n) { return new Vec(x * n, z * n); }
        Vec unit() { double n = length(); return n > 1e-6 ? scale(1 / n) : ZERO; }
        Vec rotate(double yaw) {
            double c = Math.cos(yaw), s = Math.sin(yaw);
            return new Vec(x * c + z * s, z * c - x * s);
        }
    }

    static int units(Vec v, double run) { return (int)Math.round(v.length() * RUN / run); }
    static String color(int speed) {
        return speed < RUN ? "#ff5656" : speed > RUN ? "#50f587" : "#ffffff";
    }

    private double remainder, grounded;
    private int landingSteps, lateralSide;
    private Vec previousSideVelocity = Vec.ZERO;
    private double lastSideTarget;
    private Vec lastAir = Vec.ZERO, lastGround;
    private static final double LANDING_WINDOW = .15;
    private double approachSpeed, landingSpeed, remainingLaunchTime;
    private double correctionDelay;
    private double surface = 1;

    private Vec accelerate(Vec v, Vec dir, double cap, double budget) {
        double room = cap - v.dot(dir);
        return room <= 0 ? v : v.plus(dir.scale(Math.min(room, budget)));
    }

    private Vec strafe(Vec v, Vec dir, double turn, double cap, double budget, double steering) {
        double speed = v.length(), cross = v.cross(dir);
        if (speed < 1e-6 || cap <= 0 || budget <= 0) return accelerate(v, dir, cap, budget);
        if (lateralSide != 0 && turn == 0) {
            // A steady camera during a one-key turn is not a counter-strafe.
            Vec next = accelerate(v, dir, cap, budget);
            return next.length() < speed ? v : next;
        }
        // Use the actual side key for A/D, even if the camera overtakes the
        // velocity by more than 90 degrees. Other styles use world-space input.
        boolean lateral = lateralSide != 0 && lateralSide * turn < 0;
        if (lateralSide != 0 ? !lateral : cross * turn >= 0) return accelerate(v, dir, cap, budget);
        if (lateral && cross * turn >= 0)
            return v.dot(dir) < 0 ? steer(v, speed, steering, turn, Math.PI / 2) : v;

        // Signed deviation from perpendicular. Widen the original gain window on
        // both sides of 90 degrees, keeping the same acceleration and speed caps.
        double error = Math.atan2(v.dot(dir), Math.abs(cross));
        double extent = error >= 0 ? cap : Math.min(cap, budget * .5);
        double window = Math.asin(Math.min(1, extent / speed)) * ANGLE_TOLERANCE;
        if (Math.abs(error) < window) {
            double correction = error * (1 - 1 / ANGLE_TOLERANCE);
            Vec corrected = dir.rotate(-Math.signum(cross) * correction);
            return accelerate(v, corrected, cap, budget);
        }
        if (error >= 0) return v;

        return steer(v, speed, steering, turn, -error);
    }

    private Vec steer(Vec v, double speed, double steering, double turn, double angle) {
        // On a fast synchronized turn, the wish vector can point back into the
        // current velocity. Steer along a constant-speed arc instead of braking.
        // The chord never exceeds one full air-acceleration step.
        double maxTurn = 2 * Math.asin(Math.min(1, steering / (2 * speed)));
        return v.rotate(Math.copySign(Math.min(angle, maxTurn), turn));
    }

    private double frictionLoss(double speed, double run) {
        if (speed < .1 * run / RUN) return 0;
        return Math.min(speed, Math.max(speed, tuning.stopSpeed() * run / RUN)
                * tuning.friction() * surface * STEP);
    }

    // One simulation clock for both modes. Sample the yaw at the actual step boundary.
    private Vec integrate(Vec v, Vec wish, double turn, double dt, double run,
                          boolean ground, int count, double first, double airFriction) {
        double limit = tuning.speedLimit() * run / RUN;
        if (v.length() > limit + 1e-6) return v;
        double cap = ground ? run : tuning.airCap() * run / RUN;
        double steering = tuning.airAccelerate() * run * STEP;
        double budget = ground ? tuning.accelerate() * surface * run * STEP : steering * airFriction;
        Vec end = wish.unit();
        for (int i = 0; i < count; i++) {
            if (ground) v = v.minus(v.unit().scale(frictionLoss(v.length(), run)));
            Vec dir = end.rotate(turn * ((first + i * STEP) / dt - 1));
            v = ground ? accelerate(v, dir, cap, budget) : strafe(v, dir, turn, cap, budget, steering);
            if (v.length() > limit) v = v.unit().scale(limit);
        }
        return v;
    }

    private Vec takeoff(Vec v, Vec wish, double run) {
        double before = lastAir.length(), now = v.length();
        if (before <= now || before > run * tuning.speedLimit() / RUN || now < .1 ||
                now < before * .6 || v.dot(lastAir) < .96 * now * before ||
                lastAir.dot(wish.unit()) > tuning.airCap() * run / RUN) return v;
        // Only compensate friction during the native jump confirmation window.
        // A larger loss could be a collision. Never increase speed past the last air sample.
        double expected = before;
        for (int i = 0; i < landingSteps; i++) expected -= frictionLoss(expected, run);
        if (now < expected - .01 * run) return v;
        return v.unit().scale(Math.min(before, now + before - expected));
    }

    private void clearLanding() {
        approachSpeed = landingSpeed = remainingLaunchTime = 0;
        correctionDelay = 0;
    }

    // Keep the approach speed through a short touchdown. Ground packets may
    // repeat, or the first rising packet may be our only evidence of contact.
    private Vec preserveLanding(Vec v, double vy, boolean contact, boolean fresh,
                                double run, double dt, int side, double turn) {
        if (side == 0 || side != lateralSide || turn * side > 0 || grounded > LANDING_WINDOW) {
            clearLanding();
            return v;
        }
        if (approachSpeed > 0 && (contact || vy > 1)) {
            landingSpeed = approachSpeed;
            approachSpeed = 0;
            remainingLaunchTime = .10;
        }
        if (landingSpeed == 0) return v;
        if (!contact) remainingLaunchTime -= dt;
        if (remainingLaunchTime < 0 || (!contact && vy < -.1)) {
            clearLanding();
            return v;
        }
        correctionDelay = Math.max(0, correctionDelay - dt);
        if (!fresh) return v;
        double speed = v.length();
        // Two 0.82 retention steps leave about 67% of the approach speed.
        // Respect stops, wall impacts and abrupt direction changes.
        if (speed < .60 * landingSpeed || speed < .1 || landingSpeed > run * tuning.speedLimit() / RUN ||
                v.dot(lastAir) < .80 * speed * lastAir.length()) {
            clearLanding();
            return v;
        }
        if (speed >= landingSpeed || correctionDelay > 0) return v;
        // Give the client time to apply a correction before checking again.
        correctionDelay = .055;
        return v.unit().scale(landingSpeed);
    }

    // Compare consecutive client observations, never a predicted velocity with
    // itself. A repeated packet must not refund the same loss twice.
    private Vec lateralBase(Vec v, double run, boolean contact, int side, double turn,
                            boolean fresh, double dt) {
        if (side == 0 || side * turn > 0 || contact || landingSpeed > 0) {
            previousSideVelocity = Vec.ZERO;
            lastSideTarget = 0;
            return v;
        }
        if (!fresh) return v;
        Vec previous = previousSideVelocity;
        double target = lastSideTarget;
        lastSideTarget = 0;
        previousSideVelocity = v;
        double before = previous.length(), now = v.length();
        if (side != lateralSide || previous.equals(v) || before > run * tuning.speedLimit() / RUN ||
                now < .1 || previous.dot(v) < .80 * before * now) return v;
        double maxLoss = Math.min(.15, 3 * dt);
        double reference = Math.max(before, target);
        if (now >= reference || now < reference * (1 - maxLoss)) return v;
        lastSideTarget = reference;
        return v.unit().scale(reference);
    }

    Vec tick(double dt, double run, Vec v, double vy, Vec wish, double turn, boolean ground,
             boolean allowed, boolean jumpInProgress, double material, boolean groundControl, int side) {
        if (!allowed || !Double.isFinite(dt + run + v.length() + vy + turn + wish.length() + material) ||
                dt > .15 || dt <= 0 || run <= 0) {
            reset();
            return Vec.ZERO;
        }
        boolean contact = ground && vy < 1;
        if (contact) grounded += dt;
        Vec restored = preserveLanding(v, vy, contact, groundControl, run, dt, side, turn);
        Vec base = lateralBase(v, run, contact, side, turn, groundControl, dt);
        if (restored.length() > base.length()) base = restored;
        lateralSide = side;
        double first = STEP - remainder;
        int count = (int)Math.floor((remainder + dt + 1e-9) / STEP);
        remainder = Math.max(0, remainder + dt - count * STEP);
        if (contact) {
            surface = Math.clamp(material, 0, 1);
            landingSteps += count;
            Vec previous = lastGround;
            lastGround = groundControl ? v : null;
            if (side != 0 && grounded <= LANDING_WINDOW && lastAir.length() > 0) return base.minus(v);
            // Leave brief contacts to Hytale's own jump handling.
            if (grounded > .08) lastAir = Vec.ZERO;
            if (lastAir.length() > 0 || jumpInProgress || vy != 0 || !groundControl ||
                    previous == null || count == 0 || v.length() < .01 ||
                    v.minus(previous).length() > run * .45) return Vec.ZERO;

            Vec target = integrate(previous, wish, turn, dt, run, true, count, first, 1);
            if (target.dot(v) < 0) return Vec.ZERO;
            if (target.length() > v.length() && (wish.dot(v) <= 0 || v.length() < previous.length() * .8))
                target = target.unit().scale(v.length());
            Vec delta = target.minus(v);
            double bound = run * count * .075;
            return delta.length() > bound ? delta.unit().scale(bound) : delta;
        }

        if (side == 0 && vy > 1 && landingSteps > 0) base = takeoff(v, wish, run);
        grounded = landingSteps = 0;
        lastGround = null;
        if (vy < -.1) lastAir = v;
        else if (landingSpeed == 0 && approachSpeed == 0) lastAir = Vec.ZERO;
        Vec next = integrate(base, wish, turn, dt, run, false, count, first,
                vy > 0 && vy <= SLOW_RISE ? .25 : 1);
        if (groundControl && side != 0 && turn * side <= 0)
            lastSideTarget = next.length();
        if (vy < -.1 && side != 0 && turn * side <= 0 && groundControl)
            approachSpeed = next.length();
        return next.minus(v);
    }

    void reset() {
        clearLanding();
        lastAir = Vec.ZERO;
        landingSteps = 0;
        lastGround = null;
        remainder = grounded = 0;
        previousSideVelocity = Vec.ZERO;
        lastSideTarget = 0;
        lateralSide = 0;
    }
}
