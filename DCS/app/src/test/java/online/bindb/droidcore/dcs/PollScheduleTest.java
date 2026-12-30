package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PollScheduleTest {
    @Test public void backsOffAndRecovers() {
        PollSchedule s = new PollSchedule();
        assertEquals(20, s.after(true));
        for (int expected : new int[]{20, 40, 80, 160, 300, 300, 300}) assertEquals(expected, s.after(false));
        assertEquals(20, s.after(true));
        assertEquals(20, s.after(false));
    }
}
