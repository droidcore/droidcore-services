package online.bindb.droidcore.dcs;

/** How long Corefind waits before asking for commands again. */
public final class PollSchedule {
    static final int NORMAL = 20, LONGEST = 300;
    private int failures;

    /** Seconds until the next poll: 20 normally, doubling to 5 minutes while the service fails. */
    public int after(boolean success) {
        failures = success ? 0 : Math.min(failures + 1, 5);
        return failures == 0 ? NORMAL : Math.min(LONGEST, NORMAL << (failures - 1));
    }
}
