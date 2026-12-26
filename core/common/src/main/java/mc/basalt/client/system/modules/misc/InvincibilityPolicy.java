package mc.basalt.client.system.modules.misc;

/** Immutable settings shared by the client panel and integrated server. Zero disables each health override. */
public record InvincibilityPolicy(long healthRequest, double targetHealth, boolean lockHealth, double maxHealth,
                                  boolean invulnerable, boolean infiniteTotem, boolean requireTotem,
                                  double damageMultiplier) {
    public static final InvincibilityPolicy DISABLED = new InvincibilityPolicy(0, 0, false, 0, false, false, false, 1);

    public InvincibilityPolicy forOwner(boolean published, boolean owner, boolean sameProfile) {
        return !published && owner && sameProfile ? this : DISABLED;
    }

    public boolean shouldSetHealth(long lastRequest) {
        return healthRequest != 0 && (lockHealth || healthRequest != lastRequest);
    }

    public float cappedHealth(float maximum) {
        return (float) Math.min(targetHealth, maximum);
    }

    public boolean protectsWithTotem(boolean held) {
        return infiniteTotem && (held || !requireTotem);
    }

    public float scaleDamage(float amount) {
        if (damageMultiplier <= 1 || !Double.isFinite(damageMultiplier) || !Float.isFinite(amount) || amount <= 0) {
            return amount;
        }
        return (float) Math.min(Float.MAX_VALUE, amount * damageMultiplier);
    }
}
