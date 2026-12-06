package com.paisa.app

// Bank SMS -> one money movement + category. Pure logic (no Android imports) so test/Test.kt can run it.

data class Sms(val kind: String, val amount: Long, val payee: String, val category: String)

val EXPENSE_CATS = listOf("Food", "Groceries", "Transport", "Shopping", "Bills", "Health", "Fun", "Rent", "Cash", "Investment", "Ignore", "Other")
val INCOME_CATS = listOf("Salary", "Interest", "Refund", "Ignore", "Other income")
/** These names are in the totals queries and the unsorted bucket, so they cannot be renamed or deleted. */
val FIXED_CATS = setOf("Ignore", "Other", "Other income")

/** Parse "1,234.5" -> paise; null when invalid or too big for a Long. */
fun parseMoney(s: String): Long? {
    val d = s.replace(",", "").replace("₹", "").trim().toBigDecimalOrNull() ?: return null
    return runCatching { (d * java.math.BigDecimal(100)).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact() }.getOrNull()
}

// A word matches anywhere in the text; write a leading \\b to anchor short words ("\\bola\\b").
private fun kw(vararg w: String) = Regex("(?i)(?:" + w.joinToString("|") + ")")
// First match wins, so specific words (instamart) sit above broad ones (swiggy).
// ponytail: keyword guesses; Bayes.kt covers payees these miss, and Db rules cover what you taught.
private val EXPENSE_RULES = listOf(
    "Ignore" to kw("\\bcred\\b", "dreamplug", "credit ?card", "card ?(?:bill|payment)", "(?:sbi|icici|hdfc|axis|amex|scapia|onecard|rbl|idfc|kotak) ?card", "\\bself\\b", "own account", "\\b(?:axis|icici|hdfc|sbi|kotak|idfc|federal|yes|rbl) bank\\b"),
    "Investment" to kw("groww", "zerodha", "upstox", "kuvera", "smallcase", "mutual ?fund", "\\bmf\\b", "iccl", "indian clearing", "nippon", "\\bsip\\b", "\\bnps\\b", "\\bppf\\b", "angel ?one", "5paisa", "paytm ?money", "\\bnse\\b", "\\bbse\\b", "nsdl", "cdsl", "indmoney", "stock excha"),
    "Groceries" to kw("bigbasket", "bigbaske", "blinkit", "zepto", "instamart", "dmart", "grocer", "hyper ?market", "supermarket", "more retail", "nature.?s basket", "reliance fresh", "smart bazaar", "kirana", "provision", "\\bmilk", "vegetable", "fruit", "\\bfresh"),
    "Food" to kw("swiggy", "zomato", "restaur", "resta\\b", "\\bcafe", "coffee", "mcdonald", "\\bkfc", "domino", "pizza", "burger", "starbucks", "bakery", "biryani", "hotel", "\\beats\\b", "dhaba", "\\btea\\b", "juice", "ice ?cream", "lassi", "\\bchai", "sweets", "kitchen", "foods\\b", "tiffin", "canteen", "chaat", "dosa", "idli", "shawarma"),
    "Transport" to kw("uber", "\\bola\\b", "rapido", "irctc", "redbus", "metro", "bmtc", "namma", "fuel", "petrol", "diesel", "indian ?oil", "bharat ?petroleum", "hp ?pay", "\\bshell\\b", "fastag", "netc", "parking", "\\btoll", "makemytrip", "indigo", "air ?india", "\\bcab\\b", "\\bgrab\\b", "ixigo", "goibibo", "automobile", "motors", "booking\\.com", "vnpay", "yatra", "cleartrip", "agoda", "airbnb", "\\boyo\\b", "\\bbpcl\\b", "\\biocl\\b"),
    "Shopping" to kw("amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "decathlon", "reliance", "croma", "ikea", "lifestyle", "westside", "max fashion", "\\bmall\\b", "fashion", "zudio", "pantaloons", "shoppers stop", "tanishq", "jewel", "electronic", "vijay sales", "lenskart", "firstcry"),
    "Bills" to kw("airtel", "\\bjio\\b", "vodafone", "\\bvi\\b", "bsnl", "electric", "bescom", "broadband", "fibernet", "act fiber", "\\bgas\\b", "recharge", "insurance", "\\blic\\b", "tata ?power", "\\bwater\\b", "bill ?desk", "bbps", "google ?play", "\\bapple\\b", "icloud", "\\btax\\b", "\\bloan\\b", "\\bemi\\b", "policybazaar", "acko", "google ?cloud", "chatgpt", "openai", "github", "hostinger", "namecheap"),
    "Health" to kw("pharm", "apollo", "medplus", "medical", "mdical", "medic", "hospital", "clinic", "1mg", "\\blab\\b", "diagnostic", "dental", "doctor", "netmeds", "practo", "optical"),
    "Fun" to kw("netflix", "spotify", "hotstar", "bookmyshow", "\\bprime\\b", "youtube", "pvr", "inox", "steam", "movie", "\\bgame", "\\bgym\\b", "\\bcult\\b", "sony ?liv", "zee5", "\\bclub\\b", "resort")
)
private val RENT = kw("\\brent")
private val CASH = Regex("(?i)\\b(?:withdrawn|atm)\\b")
private val CARD_RECEIVED = Regex("(?i)credit card|card ?(?:bill|payment)|cred wallet")
private val INCOME_RULES = listOf(
    "Salary" to kw("salary", "payroll", "\\bsal\\b"),
    "Interest" to kw("interest", "int\\.? ?pd", "int\\.? ?cr", "dividend"),
    "Refund" to kw("refund", "reversal", "cashback", "reversed")
)

/** Category for one SMS. Expense reads the payee only (the body names the bank and card, which would mislead). */
fun categorize(kind: String, payee: String, body: String): String {
    if (kind == "income") {
        INCOME_RULES.firstOrNull { it.second.containsMatchIn("$payee $body") }?.let { return it.first }
        return if (CARD_RECEIVED.containsMatchIn(body)) "Ignore" else "Other income"
    }
    if (CASH.containsMatchIn(body)) return "Cash"
    if (RENT.containsMatchIn(payee)) return "Rent"
    return EXPENSE_RULES.firstOrNull { it.second.containsMatchIn(payee) }?.first ?: "Other"
}

private val AMT = Regex("""(?i)(?:rs\.?|inr|₹)\s*([\d,]+(?:\.\d+)?)""")
private val DEBIT = Regex("""(?i)\b(debited|spent|withdrawn|txn of|txn for|transaction of|paid)\b|\btxn\s+(?:rs|inr|₹)|^debit\s+(?:rs|inr|₹)""")
private val CREDIT = Regex("""(?i)\b(credited|received|refund(?:ed)?)\b""")
// Not money moving: codes, statements, reminders, limits, failures.
private val SKIP = Regex(
    """(?i)\botp\b|one.time|verification|e-?statement|statement|reminder|will be debited|last day to pay|ignore if paid|""" +
        """\bfail|declin|oh no|requested money|requests? money|to be debited|not (?:been )?(?:processed|successful)|autopay|\boffers?\b|\bwin\b"""
)
// A foreign-currency spend ("USD 5.90 spent ... Avl Limit: INR 1,50,000") has no INR amount; the only INR figure is the limit.
// "Revised total due" rides on refund SMS, so "due" only skips when it is not a refund.
private val DUE = Regex("""(?i)\bdue\b""")
private val REFUND = Regex("""(?i)refund|reversal""")
private val PAID_TO = Regex("""(?i)we have received (?:a )?payment of .{1,20}? (?:for|towards) your ([A-Za-z]+)""")
private val FOREIGN = Regex("""\b(?:USD|EUR|GBP|AED|SGD|AUD|CAD|JPY|CHF|CNY|MYR|THB|HKD|NZD)\s*[\d,]+""")
private val PAYEES = listOf(
    Regex("""(?i)UPI-\d+-([A-Za-z ]+?) (?:refund|reversal)"""),            // card refund
    Regex("""(?i)^([A-Za-z ]+?) refund of"""),                              // card refund
    Regex("""(?i)\b((?:[A-Za-z0-9]+ )?[A-Za-z0-9]+) bill of (?:inr|rs)"""), // BHIM bill paid: "NETC FASTag bill of INR"
    Regex("""([A-Za-z ]{3,30}(?:MF|Mutual Fund))\s*$"""),                  // mutual fund purchase
    Regex("""IMPS/\w+/\d+/([A-Za-z ]+?)(?: For|/|\.|$)"""),                // IMPS credit
    Regex("""\bRef:? ?([A-Za-z]+-[A-Za-z]+)/"""),                          // Axis "Ref: BRN-Flexi/..."
    Regex("""(?i)(CRED wallet)"""),
    Regex("""\bfor UPI-\d+-([^.]+)\."""),                                  // ICICI card
    Regex("""(?i)\bcredited with .{1,40}? from (.+?)\. UPI"""),             // ICICI account credit
    Regex("""(?i)\bInfo ?- ?(?!UPI/)([A-Za-z][^/.]*?)(?:/|\. | Chk Bal|$)"""),       // prepaid / Axis "Info- NAME." (first slash part)
    Regex("""UPI/[A-Z0-9]+/\d+/(.+?)(?: Not you|\.| SMS|$)"""),           // Axis account
    Regex("""\d\d:\d\d:\d\d (.+?) Avl Lmt"""),                            // Axis card
    Regex("""(?i)\btxn of .{1,20}? at (.+?) on your"""),                    // Scapia
    Regex("""(?i)\bat ([A-Za-z].*?)(?: by UPI| on \d| on your|\.|, | Avl| using|$)"""), // HDFC, SBI, ICICI
    Regex("""(?i)\bon \d{1,2}-?[A-Za-z]{3}-?\d{2,4}\s+(?:on |at )?(.+?)\. Avl"""), // ICICI card
    Regex("""(?i); (.+?) credited"""),                                      // ICICI account
    Regex("""Info[- :]+([A-Za-z].+?)(?:\. Avl|$)"""),                       // Axis credits
    Regex("""(?i)\bACH-DR-(.+?)(?: WhatsApp| Not you|\. |$)"""),            // Axis auto-debit "ACH-DR-ABC LOAN COLLECTION"
    Regex("""(?i)\b(cashback)\b""")
)

// Where a captured payee runs on into boilerplate: cut it there.
private val TAIL = Regex("""(?i)\.\s|/\.|\s+Chk Bal|\s+The Available|\s+Avl|\s+against\s|\s+on\s+(?:HDFC|ICICI|SBI|Axis|your|card)""")

/** Payee identity for matching: case, spaces and punctuation ignored. */
fun payeeKey(p: String) = p.lowercase().filter { it.isLetterOrDigit() }

/**
 * Same payee? Banks cut names at different lengths ("elite automobil" / "elite automobiles priv"), so one name
 * that is the start of the other counts, once it is long enough (7 chars) to be specific.
 */
fun samePayee(a: String, b: String): Boolean {
    val x = payeeKey(a); val y = payeeKey(b)
    return x.isNotEmpty() && y.isNotEmpty() && (x == y || (minOf(x.length, y.length) >= 7 && (x.startsWith(y) || y.startsWith(x))))
}

fun parseSms(address: String, body: String): Sms? {
    val b = body.replace(Regex("\\s+"), " ").trim()
    if (SKIP.containsMatchIn(b) || FOREIGN.containsMatchIn(b) || (DUE.containsMatchIn(b) && !REFUND.containsMatchIn(b))) return null
    val amt = AMT.find(b) ?: return null
    val amount = parseMoney(amt.groupValues[1]) ?: return null
    if (amount <= 0L) return null
    // "We have received payment of Rs 1885 for your Airtel mobile": the biller got your money, so it is a spend.
    if (!CARD_RECEIVED.containsMatchIn(b)) PAID_TO.find(b)?.let { return Sms("expense", amount, it.groupValues[1], categorize("expense", it.groupValues[1], b)) }
    val d = DEBIT.find(b)?.range?.first ?: Int.MAX_VALUE
    val c = CREDIT.find(b)?.range?.first ?: Int.MAX_VALUE
    if (d == Int.MAX_VALUE && c == Int.MAX_VALUE) return null
    val kind = if (d < c) "expense" else "income"
    var payee = PAYEES.firstNotNullOfOrNull { it.find(b)?.groupValues?.get(1)?.trim() }.orEmpty().let { TAIL.split(it)[0] }.trim().take(40)
    if (payee.isEmpty() && CARD_RECEIVED.containsMatchIn(b)) payee = "Card payment"
    return Sms(kind, amount, payee, categorize(kind, payee, b))
}


private val BANKS = listOf("HDFC", "ICICI", "Axis", "SBI", "Kotak", "IDFC", "Scapia", "Federal", "Yes Bank", "RBL", "Amex", "OneCard", "IndusInd", "PNB", "Canara", "Paytm")
private val BANK_RE = BANKS.map { it to Regex("(?i)\\b" + it + "\\b") }
// the last digits of the account or card: "XX3005", "Card 2468", "A/c no. XX9999", "(XXXX51)"
private val ACCT_DIGITS = Regex("""(?i)\b(?:a/?c|acct|account|card)\s*(?:no\.?|number)?\s*[:\-]?\s*[Xx*]*(\d{2,4})\b|\([Xx*]+(\d{2,4})\)""")

/** Which account or card an SMS belongs to, as one short label ("ICICI Credit Card 3005"); empty when the SMS names none. */
fun accountOf(address: String, body: String): String {
    val b = body.replace(Regex("\\s+"), " ").trim()
    val m = ACCT_DIGITS.find(b)
    // the words just before the digits name the bank and the kind ("from your ICICI Bank account (XXXX51)")
    val near = if (m != null) b.substring(maxOf(0, m.range.first - 40), m.range.last + 1) else b
    val bank = BANK_RE.firstOrNull { it.second.containsMatchIn(near) }?.first
        ?: BANK_RE.firstOrNull { it.second.containsMatchIn(b) }?.first
        ?: BANKS.firstOrNull { address.contains(it, true) }
    val kind = when {
        Regex("(?i)credit card").containsMatchIn(near) -> "Credit Card"
        Regex("(?i)prepaid").containsMatchIn(near) -> "Prepaid Card"
        Regex("(?i)card").containsMatchIn(near) -> "Card"
        m != null || Regex("(?i)\\b(?:a/?c|acct|account)\\b").containsMatchIn(b) -> "A/c"
        else -> ""
    }
    if (bank == null && m == null) return ""
    return listOfNotNull(bank, kind.ifEmpty { null }, m?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }).joinToString(" ")
}

/**
 * Which account a label stands for: bank + the last 2 digits, so "ICICI Card 3005", "ICICI Credit Card 3005" and "ICICI A/c 05" are one.
 * Every SMS mask shows at least 2 digits. A label with no bank or no digits ("Cash", "Scapia Credit Card") is its own key.
 * shortcut: two accounts at one bank with the same last 2 digits become one; rename one apart if it happens.
 */
fun acctKey(label: String): String {
    val bank = BANKS.firstOrNull { label.startsWith("$it ") } ?: return label
    val d = Regex("\\d{2,4}$").find(label)?.value ?: return label
    return bank + "|" + d.takeLast(2)
}

/** True when any user pattern (regex, case-insensitive; plain text if the regex is invalid) occurs in [text]. */
fun skipMatch(pats: List<String>, text: String): Boolean = pats.any { p ->
    runCatching { Regex(p, RegexOption.IGNORE_CASE).containsMatchIn(text) }.getOrElse { text.contains(p, true) }
}
