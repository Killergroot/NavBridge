package com.example.navbridge

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

internal object Vibe {
    private val notes = """
        Let the pedals hum
        One bend closer
        A little breeze to borrow
        Find your quiet gear
        Wheels write small circles
        Let the street unfold
        Take the climb in pieces
        Save a smile for the crest
        The long way has its perks
        Let the spokes sing
        A soft grip goes far
        Spin your own rhythm
        There's room for a pause
        Ride the morning light
        A corner, a new view
        Small hills count too
        Take the breeze along
        Make a mile your own
        Easy legs, easy pace
        Let this block be enough
        Another rooftop passes
        A good day for two wheels
        Here comes another sky
        A tiny tour of town
        Green lanes, happy legs
        Every block has a beat
        Your wheels know the tune
        Leave room for wonder
        The next bend can wait
        An easy gear is a gift
        A pocket of open sky
        Turn circles into miles
        Settle into your spin
        A ride is time well spent
        Today's road is yours
        A little farther by bike
        Wind makes its own music
        Pedals beat the clock
        Find a patch of blue
        A short spin still counts
        Take the hill one beat
        Two wheels, one horizon
        Enjoy the in-between
        Share the shade today
        A quiet roll feels good
        Give the chain a melody
        The saddle has a story
        Take a breath at the top
        Let the day roll by
        Another bend in the book
        Let small miles add up
        A good gear feels light
        Give your pace some space
        Spin past the ordinary
        Take your pocket of calm
        Every wheel draws a loop
        A little sun, a little spin
        Roll to your own tempo
        A breeze fits every bike
        A gentle start counts
        Two wheels carry a day
        Keep a little in reserve
    """.trimIndent().lines()

    fun pendingMilestone(ride: RideStats): Int? = (ride.milestoneSent + 5).takeIf { ride.metres >= it * 1000.0 }
    fun milestone(km: Int) = "$km km milestone"
    fun lines(c: InfoContext): List<String> {
        val hour = Instant.ofEpochMilli(c.epoch).atZone(ZoneId.systemDefault()).hour
        val greeting = when (hour) {
            in 5..11 -> "Good morning, rider"
            in 12..17 -> "Good afternoon, rider"
            in 18..21 -> "Good evening, rider"
            else -> "Hello, night rider"
        }
        val stats = mutableListOf(greeting)
        val ride = c.ride
        if (ride != null) {
            stats.add("Ride time ${(c.elapsed - ride.started) / 60000} min")
            stats.add(String.format(Locale.ROOT, "Ridden %.1f km", ride.metres / 1000))
            ride.speedKmh?.let { stats.add("Pace ${it.roundToInt()} km/h") }
        }
        return buildList {
            ride?.let(::pendingMilestone)?.let { add(milestone(it)) }
            for ((index, note) in notes.withIndex()) {
                if (index % 2 == 0) add(stats[(index / 2) % stats.size])
                add(note)
            }
        }
    }
}
