package ru.scarlet.table

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CareerTest {
    private class Memory(var json: String? = null): SaveFile {
        override fun read() = json
        override fun write(value: String) { json = value }
    }

    @Test fun weeklyRewardIsAtomicAndChangesWeekOnMonday() {
        var date = LocalDate.of(2026,12,13)
        val file = Memory("{}")
        val p = Personal(file, Games(FixedChance(0))) { date }
        p.improve("hall",0)
        assertThrows(IllegalArgumentException::class.java) { p.improve("hall",0) }
        assertThrows(IllegalArgumentException::class.java) { p.improve("chips",2) }
        repeat(25) { p.play(Move(Game.SLOTS,amount = (it+1).toString()),0) }
        assertEquals(400L, p.state.xp)
        p.improve("cards",1)
        p.improve("weekly",0)
        assertEquals(450L,p.state.xp)
        assertThrows(IllegalArgumentException::class.java) { p.improve("weekly",0) }
        assertEquals(10,p.state.highlights.size)
        assertEquals("125",p.state.highlights.first().stake)
        assertEquals(p.state,Personal(file).state)
        date = date.plusDays(1)
        val week = p.refreshDaily().career
        assertEquals(0,week.played)
        assertTrue(week.claimed.isEmpty())
        assertEquals(1,week.cards)
        assertEquals(450L,p.state.xp)
    }

    @Test fun twoExitsKeepIndependentFundsAndOnlyUnpaidStakeCanBeCancelled() {
        val engine = Games(FixedChance(0))
        val move = Move(Game.CRASH,amount = "100",pick = "1.50",second = SecondBet(true,"200"))
        val start = engine.play(Wallet(),move,0)
        assertEquals("700",start.balance)
        val one = engine.tick(start,2100)
        assertEquals("850",one.balance)
        assertEquals(one,engine.play(one,Move(Game.CRASH,"cash"),2300))
        assertEquals("1050",engine.cancel(one).balance)
        val both = engine.play(one,Move(Game.CRASH,"cash2"),3500)
        assertEquals("1252",both.balance)
        assertEquals("552",both.outcomes.single().paid)
        assertEquals(1L,both.roundsPlayed)
        assertEquals(both,engine.tick(both,100000))
        assertThrows(IllegalArgumentException::class.java) { engine.play(Wallet("299"),move,0) }
    }

    @Test fun delayedTickSettlesAutoTargetsOnlyBeforeCrashAndBoundsHistory() {
        val engine = Games()
        val r = Round(Game.CRASH,"300", crashAt = 200,autoCashAt = 200,pair = FlightPair("100","200",150))
        val wallet = Wallet("700",listOf(r),crashHistory = List(20) { 120 })
        val result = engine.tick(wallet,6000)
        assertEquals("1000",result.balance)
        assertEquals(20,result.crashHistory.size)
        assertEquals(200,result.crashHistory.first())
        assertTrue(result.rounds.isEmpty())
    }

    @Test fun sessionIgnoresBackgroundAndAllowsExplicitReset() {
        val s = Session()
        val p = Preferences(reminder = 10, limit = 15)
        s.running(true,0)
        s.tick(p,600000)
        assertNotNull(s.notice)
        s.running(false,600000)
        assertFalse(s.blocked(p,2000000))
        s.running(true,2000000)
        assertTrue(s.blocked(p,2300000))
        s.reset(2300000)
        assertFalse(s.blocked(p,2300001))
    }
}
