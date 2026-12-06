import com.paisa.app.*

// Self-check for SmsParse.kt (plain JVM). build.sh runs it first; any failure stops the build.
fun check(ok: Boolean, what: String) { if (!ok) { System.err.println("FAIL: $what"); kotlin.system.exitProcess(1) } }

fun main() {
    check(parseMoney("1,234.5") == 123450L && parseMoney("₹ 0.005") == 1L, "parseMoney")
    check(parseMoney("") == null && parseMoney("abc") == null && parseMoney("99999999999999999999") == null, "parseMoney rejects junk")
    check(FIXED_CATS.all { it in EXPENSE_CATS || it in INCOME_CATS }, "every fixed category name is seeded")

    fun s(a: String, b: String) = parseSms(a, b)
    check(s("AX-ICICIT-S", "ICICI Bank Acct XX123 debited for Rs 3,450.00 on 05-Sep-26; SHOP NAME credited. UPI:1. Call 1 for dispute.") == Sms("expense", 345000L, "SHOP NAME", "Other"), "icici debit")
    check(s("AX-AXISBK-S", "INR 850.00 credited to A/c no. XX9999 on 06-04-22 at 07:20:34 IST. Info- UPI/P2A/1/SOMEONE/ICICI Ban. Avl Bal- INR 5.") == Sms("income", 85000L, "SOMEONE/ICICI Ban", "Other income"), "axis credit")
    check(s("VM-FEDSCP-S", "Hi! Your txn of ₹414.84 at Grab on your Scapia Federal Visa credit card was successful. Not you?") == Sms("expense", 41484L, "Grab", "Transport"), "scapia (credit card in body must not mean Ignore)")
    check(s("VM-HDFCBK-S", "Txn Rs.140.00\nOn HDFC Bank Card 2468\nAt q1@ybl \nby UPI 1\nOn 02-04\nNot You?") == Sms("expense", 14000L, "q1@ybl", "Other"), "hdfc multi-line")
    check(s("VM-HDFCBK-S", "Rs.899.00 spent at APOLLO PHARMACY on HDFC Bank Card 2468 on 09-Nov-26.")?.payee == "APOLLO PHARMACY", "payee cut before 'on HDFC'")
    check(s("BP-ICICIT-S", "Dear Customer, Rs 244.00 debited from ICICI Bank Prepaid Card 3579 on 11-Nov-26. Info- LASSI MAGIC. The Available Balance is Rs 7,763.00 .")?.payee == "LASSI MAGIC", "prepaid payee")
    check(s("VK-AXISBK-S", "INR 90000.00 credited to A/c no. XX4821 on 16-09-26 at 20:36:45 IST. Info - BRN-Flexi/900000000000001/. Chk Bal http://x")?.payee == "BRN-Flexi", "axis chk bal")
    check(s("AX-ICICIT-S", "ICICI Bank Credit Card XX3005 debited for INR 2,895.00 on 07-Nov-26 for UPI-123456789012-FEET FAS. To dispute call 1")?.payee == "FEET FAS", "icici card upi payee")
    check(s("AX-ICICIT-S", "Dear Customer, Acct XX551 is credited with Rs 1800.00 on 08-Nov-26 from ASHA RAO. UPI:210987654321-ICICI Bank.")?.payee == "ASHA RAO", "icici credit payee")
    check(s("AX-SBICRD-S", "Transaction of Rs.199.00 at NETFLIX against E-mandate (SiHub ID - YP1) registered by you has been debited")?.payee == "NETFLIX", "e-mandate payee")
    check(s("VM-X-S", "Your OTP is 123456. Rs 500 will be debited") == null, "otp ignored")
    check(s("VM-X-S", "USD 5.90 spent using ICICI Bank Card XX0002 on 07-Jul-25 on OPENAI. Avl Limit: INR 1,50,000.00.") == null, "foreign currency ignored")
    check(s("VM-X-S", "Balance is Rs 500.00") == null, "no direction ignored")
    check(s("VM-X-S", "Rs 500.00 debited from A/c XX12 on 05-Nov-26. Info- UPI/P2A/1/SHERWIN ROY/HDFC. Avl Bal Rs 90")?.amount == 50000L, "payee with 'win' is not an offer")
    check(s("VM-X-S", "Rs 250.00 spent at DARWIN FOODS on card 2468")?.amount == 25000L && s("VM-X-S", "Rs 90 debited. Info- COFFEE OFFERS")?.amount == null, "'offer' stays a skip word, 'win' inside a name does not")
    check(s("VM-X-S", "Win Rs 500 cashback! Rs 99 debited") == null, "promo 'win' still skipped")
    check(s("VM-X-S", "Payment of Rs 500.00 has been received on your ICICI Bank Credit Card XX1234")?.category == "Ignore", "card bill payment = Ignore")

    check(categorize("expense", "SWIGGY INSTAMART", "") == "Groceries", "instamart before swiggy")
    check(categorize("expense", "Swiggy", "") == "Food" && categorize("expense", "UBER INDIA", "") == "Transport", "food / transport")
    check(categorize("expense", "", "Rs 2000 withdrawn from ATM") == "Cash", "atm")
    check(categorize("expense", "Amazon Pay", "debited from your credit card") == "Shopping", "payee only for expense")
    check(categorize("expense", "CRED", "") == "Ignore" && categorize("expense", "Recreation Hall", "") == "Other", "word boundary")
    check(categorize("income", "ACME CORP", "Salary credited") == "Salary" && categorize("income", "", "Interest credited") == "Interest", "income cats")
    check(categorize("income", "", "UPI refund") == "Refund", "refund")
    check(skipMatch(listOf("self transfer", "cred|rent"), "Paid to X SELF TRANSFER") && skipMatch(listOf("cred|rent"), "my RENT") && !skipMatch(listOf("[bad"), "abc") && skipMatch(listOf("[bad"), "a [bad b"), "skipMatch")

    // ---- real-inbox formats seen in the 2026-11 parser pass ----
    fun full(a: String, b: String) = parseSms(a, b)
    check(full("AX-ICICIT-S", "Hi X, we have received payment of Rs. 599.00 for your Airtel mobile 1234. To download the payment receipt, click https://a.b/c .") == Sms("expense", 59900L, "Airtel", "Bills"), "biller paid is a spend")
    check(full("AX-ICICIT-S", "Last day to pay SBI Card bill of Rs 12345.67 for 4455. To pay visit icici.co/x . Ignore if paid-ICICI Bank.") == null, "payment reminder skipped")
    check(full("AX-ICICIT-S", "Addlt. Purchase txn of Rs.5,000.00, dtd 12/05/2026 has been processed. Click s.ni-mf.in/x for more details on txn. Nippon India MF")
        == Sms("expense", 500000L, "Nippon India MF", "Investment"), "mutual fund purchase")
    check(full("VM-X-S", "State Bank of India - NETC FASTag bill of INR 500.00 paid for Vehicle Number- KA00 from your ICICI Bank account (XXXX51) using BHIM. Refer txn history.")?.let { it.payee to it.category } == ("NETC FASTag" to "Transport"), "fastag bill")
    check(full("VM-X-S", "SBI Card bill of INR 12345.67 paid for Mobile Number- 34 from your AXIS BANK account (XX4821) using BHIM.")?.category == "Ignore", "card bill paid = Ignore")
    check(full("AX-ICICIT-S", "UPI-111122223333-Bigbaske refund of Rs 508.66 credited to ICICI Bank Credit Card XX3005 on 25-AUG-26. Revised total due Rs 20,000.00, minimum due Rs 2")
        == Sms("income", 50866L, "Bigbaske", "Refund"), "card refund is Refund income, not skipped for 'due'")
    check(full("VM-X-S", "Update from CRED wallet:  You have successfully paid Rs.80.0 and your updated wallet balance is Rs.55.1.")?.category == "Ignore", "cred wallet")
    check(full("VK-AXISBK-S", "Debit INR 15500.00 Axis Bank A/c XX4821 04-12-26 10:15:18 ACH-DR-ABC LOAN COLLECTION WhatsApp BAL to 910000000001 Not You? SMS BLOCKALL CustID to 910000000002") == Sms("expense", 1550000L, "ABC LOAN COLLECTION", "Bills"), "axis 'Debit INR' loan EMI")
    check(full("VK-AXISBK-S", "INR 20000.00 credited to Axis Bank A/c XX4821 on 11-11-26 at 18:52:00 IST. Ref: BRN-Flexi/900000000000002/.View") ?.payee == "BRN-Flexi", "axis ref payee")
    check(categorize("expense", "BHARTIAIRTELLTD", "") == "Bills" && categorize("expense", "Hosur Road (P1) Toll", "") == "Transport", "substring keywords")
    check(categorize("expense", "Balaji Mdical And General", "") == "Health" && categorize("expense", "GROWW INVEST TECH P", "") == "Investment", "typo keyword + investment")
    check(categorize("expense", "Grand Hotel", "") == "Food" && categorize("expense", "Recreation Club", "") == "Fun", "club is Fun; no accidental cred match")

    // ---- Bayes: learns merchants from labelled payees, stays quiet on names ----
    val nb = Bayes()
    listOf("Sri Saravana Bakeries" to "Food", "Namaste Restaurant" to "Food", "Udupi Restaurant Koramangala" to "Food", "Hotel Saravana Bhavan" to "Food",
        "Apollo Pharmacy" to "Health", "Kauvery Hospital" to "Health", "Sri Balaji Medical Stores" to "Health", "Medplus Pharmacy" to "Health",
        "Hosur Road Toll Plaza" to "Transport", "Hoskote Toll Plaza" to "Transport", "Uber India" to "Transport", "Rapido Bike Taxi" to "Transport")
        .forEach { (p, l) -> nb.train(p, l) }
    check(nb.predict("Thalassery Restauran") == "Food", "bayes: truncated restaurant -> Food")
    check(nb.predict("Mysore Road Toll Plaza") == "Transport", "bayes: toll plaza")
    check(nb.predict("Ravi Shankar") == null && nb.predict("Manjunath K S") == null && nb.predict("zz") == null, "bayes: unfamiliar names -> null")
    check(Bayes().predict("anything") == null, "bayes: untrained -> null")
    val w = Bayes(); w.train("Rent Mohan", "Rent", 3); w.train("Mohan Sweets", "Food")
    check(w.predict("Rent Mohan") == "Rent", "bayes: weighted example wins")
    // ---- Memory: one payee, two purposes; amount (then time, day, account) decides ----
    fun at(d: Int, h: Int) = java.time.LocalDateTime.of(2026, 11, d, h, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val mixed = Memory(listOf(
        Ex("Ramesh K", 15000, at(12, 21), "Axis A/c 1", "Food"), Ex("Ramesh K", 9000, at(14, 20), "Axis A/c 1", "Food"),
        Ex("Ramesh K", 4500000, at(5, 10), "Axis A/c 1", "Education"),
        Ex("Apollo Pharmacy", 50000, at(3, 11), "", "Health"), Ex("Razorpay", 99900, at(2, 9), "", "Bills")))
    check(mixed.guess(Ex("Ramesh K", 12000, at(18, 20), "Axis A/c 1")) == Guess("Food", false), "memory: small evening spend -> Food guess")
    check(mixed.guess(Ex("RAMESH K", 4000000, at(4, 11), "Axis A/c 1")) == Guess("Education", false), "memory: large spend -> Education guess")
    check(mixed.guess(Ex("Ramesh K", 500000, at(10, 12), "Axis A/c 1")) == Guess(null, false), "memory: amount far from both -> no guess")
    check(mixed.guess(Ex("Apollo Pharmacy", 200000, at(20, 22))) == Guess("Health", true), "memory: payee always sorted one way -> sure")
    check(mixed.guess(Ex("Apollo Pharmacy", 3000000, at(20, 22))) == Guess("Health", false), "memory: one-way payee, 10x the amount -> only a guess")
    val un = setOf("Other", "Other income")
    val card = Memory(listOf(Ex("Card payment", 500000, at(3, 10), "", "Ignore")))
    check(combine(card.guess(Ex("Card payment", 5000000, at(9, 10))), null, "Ignore", un, "Other income") { null } == ("Ignore" to 0), "combine: no memory answer -> keyword Ignore stays")
    check(combine(card.guess(Ex("Card payment", 500000, at(9, 10))), null, "Ignore", un, "Other income") { null } == ("Ignore" to 0), "combine: generic guess that keywords agree with is sure")
    check(combine(Guess(null, false), "Food", "Other", un, "Other") { "Fun" } == ("Other" to 0), "combine: payee sorted two ways -> Other, not rule or Bayes")
    check(combine(Guess("Food", false), null, "Other", un, "Other") { null } == ("Food" to 1), "combine: memory guess -> auto")
    check(combine(null, "Rent", "Other", un, "Other") { "Fun" } == ("Rent" to 0) && combine(null, null, "Other", un, "Other") { "Fun" } == ("Fun" to 1), "combine: rule, then Bayes")
    check(mixed.guess(Ex("Razorpay", 99900, at(2, 9))) == Guess("Bills", false), "memory: gateway payee is never sure")
    check(mixed.guess(Ex("Razorpay", 5000, at(2, 9))) == Guess(null, false), "memory: gateway payee, unlike amount -> no guess")
    check(mixed.guess(Ex("Ravi Shankar", 15000, at(12, 21))) == null && mixed.guess(Ex("", 15000, at(12, 21))) == null, "memory: unknown or blank payee -> null")
    check(GENERIC.containsMatchIn("Dodo Payments Inc") && GENERIC.containsMatchIn("Axis Bank") && !GENERIC.containsMatchIn("Zerodha Broking"), "generic payees")
    check(samePayee("elite automobil", "Elite Automobiles Priv") && samePayee("BRIGHTPATH ACADE", "brightpathacademypvtltd"), "samePayee: truncated spellings")
    check(!samePayee("Grab", "Grabbit Foods") && !samePayee("Anish", "Anish Kumar") && !samePayee("", "x"), "samePayee: short names stay exact")
    check(categorize("expense", "Axis Bank", "") == "Ignore" && categorize("expense", "POLICYBAZAAR", "") == "Bills" && categorize("expense", "Elite Automobiles", "") == "Transport", "bank / insurance / automobile keywords")
    // ---- accounts: which bank account or card an SMS came from ----
    check(accountOf("AX-ICICIT-S", "ICICI Bank Credit Card XX3005 debited for INR 2,895.00 on 07-Nov-26 for UPI-9-FEET FAS.") == "ICICI Credit Card 3005", "acct: icici card")
    check(accountOf("VM-HDFCBK-S", "Txn Rs.140.00\nOn HDFC Bank Card 2468\nAt q1@ybl") == "HDFC Card 2468", "acct: hdfc card")
    check(accountOf("VK-AXISBK-S", "INR 850.00 credited to A/c no. XX9999 on 06-04-22 at 07:20:34 IST.") == "Axis A/c 9999", "acct: axis from sender")
    check(accountOf("AX-ICICIT-S", "Dear Customer, Rs 244.00 debited from ICICI Bank Prepaid Card 3579 on 11-Nov-26.") == "ICICI Prepaid Card 3579", "acct: prepaid")
    check(accountOf("VM-X-S", "SBI Card bill of INR 12345.67 paid for Mobile Number- 34 from your AXIS BANK account (XX4821) using BHIM.") == "Axis A/c 4821", "acct: paying account, not the biller")
    check(accountOf("VM-FEDSCP-S", "Hi! Your txn of ₹414.84 at Grab on your Scapia Federal Visa credit card was successful.") == "Scapia Credit Card", "acct: no digits")
    check(accountOf("VM-X-S", "Hello") == "", "acct: none")
    check(acctKey("ICICI Credit Card 3005") == acctKey("ICICI Card 3005") && acctKey("ICICI Card 3005") == acctKey("ICICI A/c 05"), "key: one card, three wordings")
    check(acctKey("Axis A/c 9999") == acctKey("Axis A/c 99") && acctKey("Axis A/c 9999") != acctKey("HDFC A/c 9999"), "key: bank counts, mask length does not")
    check(acctKey("Yes Bank A/c 1234") == "Yes Bank|34", "key: two-word bank")
    check(acctKey("Scapia Credit Card") == "Scapia Credit Card" && acctKey("Cash") == "Cash" && acctKey("Card 3005") == "Card 3005", "key: no bank or no digits is its own key")
    // ---- review reminder: next time ----
    fun dt(d: Int, h: Int, m: Int) = java.time.LocalDateTime.of(2026, 12, d, h, m)  // 4 Dec 2026 is a Friday
    check(Remind.next(dt(4, 9, 0), Remind.DAILY, 1200, 7, 1) == dt(4, 20, 0) && Remind.next(dt(4, 21, 0), Remind.DAILY, 1200, 7, 1) == dt(5, 20, 0), "remind: daily today, else tomorrow")
    check(Remind.next(dt(4, 9, 0), Remind.WEEKLY, 1200, 7, 1) == dt(6, 20, 0) && Remind.next(dt(4, 21, 0), Remind.WEEKLY, 1200, 5, 1) == dt(11, 20, 0), "remind: weekly day, a week later when passed")
    check(Remind.next(dt(4, 9, 0), Remind.MONTHLY, 1200, 7, 4) == dt(4, 20, 0) && Remind.next(dt(4, 21, 0), Remind.MONTHLY, 1200, 7, 4) == java.time.LocalDateTime.of(2027, 1, 4, 20, 0), "remind: monthly, across a year end")
    check(Remind.next(java.time.LocalDateTime.of(2027, 1, 31, 21, 0), Remind.MONTHLY, 1200, 7, 31) == java.time.LocalDateTime.of(2027, 2, 28, 20, 0), "remind: day 31 in a short month -> last day")
    println("self-check OK")
}
