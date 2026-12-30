package com.phoneuse.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenNumbersTest {
    private fun becomes(said: String, text: String) = assertEquals(text, SpokenNumbers.fix(said))
    private fun stays(said: String) = becomes(said, said)

    @Test fun twoNeighbouringNumbersAreAboutThatMany() {
        becomes("Scroll two three posts on Instagram.", "Scroll 2-3 posts on Instagram.")
        becomes("Scroll two, three posts on Instagram.", "Scroll 2-3 posts on Instagram.")
        becomes("Scroll Instagram too, three posts.", "Scroll Instagram 2-3 posts.")
        becomes("scroll 2 3 posts", "scroll 2-3 posts")
        becomes("Send four-five photos to Rahul on WhatsApp.", "Send 4-5 photos to Rahul on WhatsApp.")
        becomes("Remind me in ten fifteen minutes to check the oven.", "Remind me in 10-15 minutes to check the oven.")
        becomes("No, two three posts", "No, 2-3 posts")
        becomes("Try it two three times", "Try it 2-3 times")
    }

    @Test fun otherNumbersStayAsTheyWereSaid() {
        stays("Scroll twenty-three posts on Instagram.")
        stays("Scroll 23 posts")
        stays("Set an alarm for six thirty tomorrow morning.")
        stays("Call 9876543210.")
        stays("Call nine eight seven six five four")
        stays("Read chapter two three times")
        stays("What is two hundred and fifty times three?")
        stays("Reply to the last two or three messages.")
        stays("Book an Uber at five fifteen.")
        stays("Me too, three is enough")
        stays("One two three four people")
        stays("Go to three contacts")
    }
}
