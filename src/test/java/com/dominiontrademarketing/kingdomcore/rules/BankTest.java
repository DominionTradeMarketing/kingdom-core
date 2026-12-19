package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class BankTest {
    private final BankSettings b = BankSettings.DEFAULTS;

    @Test
    void deathLossIsSmallAndCapped() {
        assertEquals(10, b.deathLoss(100, 10));
        assertEquals(0, b.deathLoss(9, 10), "rounds down, so small purses lose nothing");
        assertEquals(150, b.deathLoss(100_000, 10), "capped");
        assertEquals(0, b.deathLoss(0, 10));
        assertEquals(0, b.deathLoss(-5, 10));
    }

    @Test
    void newPlayersLoseNothing() {
        assertEquals(0, b.deathLoss(1000, 4));
        assertEquals(100, b.deathLoss(1000, 5));
    }

    @Test
    void interestIsOnePercentCapped() {
        assertEquals(10, b.dailyInterest(1000));
        assertEquals(0, b.dailyInterest(99));
        assertEquals(50, b.dailyInterest(1_000_000));
        assertEquals(0, b.dailyInterest(0));
    }

    @Test
    void interestCatchesUpAtMostAWeek() {
        assertEquals(0, b.interestSince(1000, -1, 20_000), "first visit pays nothing");
        assertEquals(0, b.interestSince(1000, 20_000, 20_000), "same day pays nothing");
        assertEquals(10, b.interestSince(1000, 19_999, 20_000));
        // 1000 -> 1010 -> 1020 -> 1030: 10 + 10 + 10
        assertEquals(30, b.interestSince(1000, 19_997, 20_000));
        assertEquals(350, b.interestSince(1_000_000, 19_000, 20_000), "7 days at the 50 cap");
    }

    @Test
    void parsesSettings() {
        BankSettings s = BankSettings.fromJson("bank", JsonParser.parseString(
                "{\"death_loss_percent\": 20, \"death_loss_max\": 300, \"safe_below_level\": 0, \"interest_percent_per_day\": 2,"
                        + " \"interest_max_per_day\": 100, \"catch_up_days\": 3, \"quick_amounts\": [5, -1, 25]}").getAsJsonObject());
        assertEquals(20, s.deathLoss(100, 1));
        assertEquals(300, s.deathLoss(100_000, 1));
        assertEquals(20, s.dailyInterest(1000));
        assertEquals(300, s.interestSince(1_000_000, 0, 10));
        assertArrayEquals(new long[] {5, 25}, s.quickAmounts());
        BankSettings empty = BankSettings.fromJson("bank", JsonParser.parseString("{}").getAsJsonObject());
        assertEquals(b.deathLossMax(), empty.deathLossMax());
        assertArrayEquals(b.quickAmounts(), empty.quickAmounts());
    }

    @Test
    void pocketMoney() {
        assertEquals(100, b.pocket(-1), "default pocket");
        assertEquals(0, b.pocket(0));
        assertEquals(240, BankSettings.autoDeposit(340, 100));
        assertEquals(0, BankSettings.autoDeposit(80, 100), "below the pocket stays carried");
        assertEquals(340, BankSettings.autoDeposit(340, 0));
        assertEquals(0, BankSettings.autoDeposit(1_000_000, BankSettings.KEEP_ALL), "keep everything");
        BankSettings s = BankSettings.fromJson("bank", JsonParser.parseString(
                "{\"pocket_default\": 250, \"pocket_choices\": [0, -5, 1000]}").getAsJsonObject());
        assertEquals(250, s.pocket(-1));
        assertArrayEquals(new long[] {0, 1000}, s.pocketChoices());
    }
}
