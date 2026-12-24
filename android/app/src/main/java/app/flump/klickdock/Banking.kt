package app.flump.klickdock

/** Well-known banks and PayPal, which get Banking mode without being asked. Only a bank's own domain belongs here. */
object Banking {
    private val KNOWN = setOf(
        "paypal.com", "wise.com", "revolut.com", "americanexpress.com",
        // UK
        "barclays.co.uk", "barclaycard.co.uk", "hsbc.co.uk", "firstdirect.com", "lloydsbank.com", "lloydsbank.co.uk", "halifax.co.uk",
        "halifax-online.co.uk", "bankofscotland.co.uk", "natwest.com", "rbs.co.uk", "santander.co.uk", "nationwide.co.uk", "tsb.co.uk",
        "monzo.com", "starlingbank.com", "virginmoney.com", "co-operativebank.co.uk", "metrobankonline.co.uk", "tescobank.com",
        // Ireland
        "aib.ie", "bankofireland.com",
        // US
        "chase.com", "bankofamerica.com", "wellsfargo.com", "citi.com", "capitalone.com", "usbank.com", "pnc.com", "truist.com",
        "discover.com", "schwab.com", "fidelity.com",
        // Canada
        "rbc.com", "rbcroyalbank.com", "td.com", "scotiabank.com", "bmo.com", "cibc.com",
        // Australia and New Zealand
        "commbank.com.au", "westpac.com.au", "anz.com", "anz.com.au", "anz.co.nz", "nab.com.au", "asb.co.nz"
    )
    fun known(host: String): Boolean = AdEngine.registrable(host.lowercase()) in KNOWN
}
