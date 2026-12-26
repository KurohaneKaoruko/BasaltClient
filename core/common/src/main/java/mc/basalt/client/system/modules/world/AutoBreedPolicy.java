package mc.basalt.client.system.modules.world;

/** Pure eligibility rules shared by AutoBreed and regression checks. */
public final class AutoBreedPolicy {
    private AutoBreedPolicy() {
    }

    public static boolean eligible(boolean alive, boolean adult, boolean inLove, boolean food,
                                   double distanceSqr, double rangeSqr, int cooldown) {
        return alive && adult && !inLove && food && Double.isFinite(distanceSqr)
                && distanceSqr <= rangeSqr && cooldown <= 0;
    }
}
