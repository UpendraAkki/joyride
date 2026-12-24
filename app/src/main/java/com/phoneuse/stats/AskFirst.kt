package com.phoneuse.stats

import java.util.Locale

/**
 * Where nothing may be counted before the person says yes: the EU with its far-off parts, the EEA, the United Kingdom
 * with its islands, and Switzerland. Elsewhere the first page says that steps are counted, and Settings turns it off.
 */
internal object AskFirst {
    private val COUNTRIES = (
        "AT BE BG HR CY CZ DK EE FI FR DE GR HU IE IT LV LT LU MT NL PL PT RO SK SI ES SE " +
            "AX GF GP MQ RE YT MF IS LI NO GB GG JE IM GI CH"
        ).split(' ').toSet()

    /** [countries]: every country the phone names (language, SIM, network; blank ones know nothing). None: ask. */
    fun here(countries: List<String>, timeZone: String): Boolean {
        val known = countries.filter { it.isNotBlank() }.map { it.uppercase(Locale.ROOT) }
        return known.isEmpty() || known.any { it in COUNTRIES } || timeZone.startsWith("Europe/") || timeZone.startsWith("Atlantic/")
    }
}
