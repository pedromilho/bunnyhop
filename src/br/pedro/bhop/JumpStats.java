package br.pedro.bhop;

import java.util.Locale;

/** Approximate client jump arcs from server position samples. */
final class JumpStats {
    private boolean grounded, airborne;
    private double floor, apex, elapsed;
    private int launch;
    private String last = "";
    private String landing = "";
    private int descentSpeed, lowestSpeed;
    private double sinceContact;

    void sample(boolean active, boolean ground, double vy, double y, int speed, double dt) {
        if (!active || !Double.isFinite(y) || dt <= 0 || dt > .15) {
            grounded = airborne = false;
            descentSpeed = 0;
            return;
        }
        if (!ground && vy < -.1) {
            descentSpeed = lowestSpeed = speed;
            sinceContact = 0;
        } else if (descentSpeed > 0) {
            sinceContact += dt;
            lowestSpeed = Math.min(lowestSpeed, speed);
            if (vy > 1 && sinceContact >= .13) {
                landing = " | Landing (in/min/out) " + descentSpeed + "/" + lowestSpeed + "/" + speed + " u/s";
                descentSpeed = 0;
            } else if (sinceContact > .30) {
                descentSpeed = 0;
            }
        }
        if (ground && vy < 1) {
            if (airborne && apex > 0) {
                last = String.format(Locale.ROOT, " | Last jump %d u/s, %.2f blocks, %.3f s", launch, apex, elapsed);
            }
            grounded = true;
            airborne = false;
            floor = y;
            launch = speed;
            return;
        }
        if (grounded && vy > 1) {
            airborne = true;
            apex = elapsed = 0;
        }
        grounded = false;
        if (airborne) {
            apex = Math.max(apex, y - floor);
            elapsed += dt;
        }
    }

    String summary() { return last + landing; }
}
