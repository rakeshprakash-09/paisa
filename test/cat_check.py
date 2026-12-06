#!/usr/bin/env python3
"""Check the category management SQL in Db.kt without a device.

Reads the statements out of app/src/com/paisa/app/Db.kt, runs them on an in-memory DB with the
app's schema, and asserts what the user is promised:
  seed      -> the built-in constants become rows, in order
  renameCat -> row, entries and payee rules follow; older aliases point at the new name
  delCat    -> row goes, entries and rules fall back to Other, and the old guess is aliased too
Run: python3 test/cat_check.py
"""
import re
import sqlite3
import sys
from pathlib import Path

APP = Path(__file__).resolve().parent.parent / "app/src/com/paisa/app"
SRC = (APP / "Db.kt").read_text()
PARSE = (APP / "SmsParse.kt").read_text()

SCHEMA = """
CREATE TABLE txn(id INTEGER PRIMARY KEY AUTOINCREMENT, sig TEXT NOT NULL UNIQUE, kind TEXT NOT NULL,
  amount INTEGER NOT NULL, date INTEGER NOT NULL, payee TEXT NOT NULL, category TEXT NOT NULL,
  skip INTEGER NOT NULL DEFAULT 0, auto INTEGER NOT NULL DEFAULT 0, taught INTEGER NOT NULL DEFAULT 0);
CREATE TABLE rule(payee TEXT NOT NULL, kind TEXT NOT NULL, category TEXT NOT NULL, PRIMARY KEY(payee, kind));
CREATE TABLE cat(kind TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(kind, name));
CREATE TABLE cat_alias(kind TEXT NOT NULL, old TEXT NOT NULL, new TEXT NOT NULL, PRIMARY KEY(kind, old));
"""


def body(fn):
    m = re.search(r"fun " + fn + r"\([^)]*\)[^{\n]*\{(.*?)\n    \}", SRC, re.S)
    assert m, "Db." + fn + " not found"
    return m.group(1)


def run(db, fn, vals):
    for sql, names in stmts(fn):
        db.execute(sql, [vals[n] for n in names])


def kotlin_list(name):
    m = re.search(r"val " + name + r" = listOf\(([^)]*)\)", PARSE)
    assert m, name + " not found"
    return re.findall(r'"([^"]*)"', m.group(1))


def ops(fn):
    """Everything Db.<fn> does, in order: execSQL statements (with or without bind args) and a seed(db) call."""
    b = body(fn)
    out = [(m.start(), "sql", m.group(1), [a.strip() for a in (m.group(2) or "").split(",") if a.strip()]) for m in
           re.finditer(r'execSQL\("((?:[^"\\]|\\.)*)"(?:\s*,\s*arrayOf<Any>\(([^)]*)\))?\)', b)]
    out += [(m.start(), "seed", None, None) for m in re.finditer(r"seed\(db\)", b)]
    return [o[1:] for o in sorted(out)]


def stmts(fn):
    return [(sql, names) for what, sql, names in ops(fn) if what == "sql"]


def seed(db):
    gone = {(k, o) for k, o in db.execute("SELECT kind,old FROM cat_alias")}  # a deleted name stays out
    for i, kind in enumerate(("expense", "income")):  # same order as Db.seed
        sql, names = stmts("seed")[i]
        for name in kotlin_list("EXPENSE_CATS" if i == 0 else "INCOME_CATS"):
            if (kind, name) not in gone:
                db.execute(sql, [name] * len(names))


def check(ok, what):
    if not ok:
        print("FAIL:", what)
        sys.exit(1)


def cats(db, kind="expense"):
    return [r[0] for r in db.execute("SELECT name FROM cat WHERE kind=? ORDER BY rowid", (kind,))]


def txns(db):
    return sorted(db.execute("SELECT payee,category FROM txn").fetchall())


def aliases(db):
    return sorted(db.execute("SELECT old,new FROM cat_alias WHERE kind='expense'").fetchall())


def main():
    # 1. a fresh install: the built-in constants become rows, in their own order
    db = sqlite3.connect(":memory:")
    db.executescript(SCHEMA)
    seeds = stmts("seed")
    check(len(seeds) == 2, "seed has one insert per kind")
    for i, kind in enumerate(("expense", "income")):  # same order as Db.seed
        want = kotlin_list("EXPENSE_CATS" if i == 0 else "INCOME_CATS")
        sql, names = seeds[i]
        check("VALUES('" + kind + "',?" in sql, "seed row %d is the %s kind" % (i, kind))
        for name in want:
            db.execute(sql, [name] * len(names))
        check(cats(db, kind) == want, kind + " seed order")
    check('from in FIXED_CATS' in body("renameCat") and 'name in FIXED_CATS' in body("delCat"),
          "the fixed names are guarded")
    check(set(kotlin_list("EXPENSE_CATS")) >= {"Ignore", "Other"} and "Other income" in kotlin_list("INCOME_CATS"),
          "fixed names are seeded")

    # 2. rename: entries and rules follow, and the parser's old guess is aliased to the new name
    db.execute("INSERT INTO txn(sig,kind,amount,date,payee,category,taught) VALUES('manual|1','expense',100,1,'Tea stall','Fun',1),('manual|2','expense',200,2,'Big bazaar','Food',1)")
    db.execute("INSERT INTO rule VALUES('tea stall','expense','Fun'),('big bazaar','expense','Food')")
    run(db, "renameCat", {"kind": "expense", "from": "Fun", "to": "Entertainment"})
    check(cats(db) == kotlin_list("EXPENSE_CATS")[:6] + ["Entertainment"] + kotlin_list("EXPENSE_CATS")[7:], "renamed in place")
    check(all(c == "Entertainment" for p, c in txns(db) if p == "Tea stall"), "renamed entries")
    check([r[0] for r in db.execute("SELECT category FROM rule WHERE payee='tea stall'")] == ["Entertainment"], "renamed rule")
    check(aliases(db) == [("Fun", "Entertainment")], "alias for the parser guess")

    run(db, "renameCat", {"kind": "expense", "from": "Entertainment", "to": "Khana"})
    check(aliases(db) == [("Entertainment", "Khana"), ("Fun", "Khana")], "older aliases repointed")

    # 3. a name that is live again needs no alias
    run(db, "addCat", {"kind": "expense", "name": "Khana"})
    check([a for a in aliases(db) if a[0] == "Khana"] == [], "live name unaliased")

    # 4. delete: entries and rules fall back to Other, the parser's old guess too
    run(db, "delCat", {"kind": "expense", "name": "Food", "other": "Other"})
    check("Food" not in cats(db), "deleted row")
    check(txns(db) == [("Big bazaar", "Other"), ("Tea stall", "Khana")], "delete fallback")
    check(("Food", "Other") in aliases(db), "alias after delete")
    check(list(db.execute("SELECT payee,taught FROM txn ORDER BY payee")) == [("Big bazaar", 0), ("Tea stall", 1)], "deleted category is no longer your choice")
    check([c for (c,) in db.execute("SELECT category FROM rule")] == ["Khana", "Other"], "rule fallback")

    # 5. the income wording writes Other income and leaves the expense list alone
    before = cats(db)
    run(db, "delCat", {"kind": "income", "name": "Refund", "other": "Other income"})
    check(cats(db) == before, "income delete touches only income")

    # 6. reorder: the seeded names come back in front (the ones you deleted stay out), your own rows after
    db.execute("INSERT INTO cat VALUES('expense','Education')")
    db.execute("DELETE FROM cat WHERE kind='expense' AND name='Transport'")
    db.execute("INSERT INTO cat VALUES('expense','Transport')")  # as if a rename moved it to the end
    check(cats(db)[0] == "Groceries" and cats(db)[-1] == "Transport", "order before reorder")
    check("cat_alias" in body("seed") and "gone" in body("seed"), "seed skips a deleted name")
    for i, (what, sql, names) in enumerate(ops("reorder")):
        if what == "seed":
            seed(db)
        else:
            db.execute(sql, [n for n in names])
    check(cats(db) == [c for c in kotlin_list("EXPENSE_CATS") if c not in ("Food", "Fun")] + ["Khana", "Education"],
          "reorder puts the seed order back")
    check(cats(db, "income") == [c for c in kotlin_list("INCOME_CATS") if c != "Refund"], "reorder keeps the other kind too")

    # 7. entries: purge keeps hand-made ones, sigCount counts one SMS text and its "#n" copies (and treats % and _ as plain text)
    e = sqlite3.connect(":memory:")
    e.executescript(SCHEMA)
    for sig in ("manual|1", "a|1|x", "a|1|x#1", "a|1|xy", "a|1|50%", "a|1|500"):
        e.execute("INSERT INTO txn(sig,kind,amount,date,payee,category) VALUES(?,'expense',100,1,'p','Other')", (sig,))
    purge = re.search(r'fun purgeBefore\([^)]*\)[^"]*delete\("txn", "([^"]*)"', SRC).group(1)
    count = re.search(r'fun sigCount\([^)]*\)[^"]*rawQuery\("([^"]*)"', SRC).group(1)
    n = lambda base: e.execute(count, (base,)).fetchone()[0]
    check(n("a|1|x") == 2 and n("a|1|50%") == 1 and n("a|1|5_0") == 0 and n("a|1|nope") == 0, "sigCount")
    e.execute("DELETE FROM txn WHERE " + purge, (100,))
    check([r[0] for r in e.execute("SELECT sig FROM txn")] == ["manual|1"], "purge removes old SMS entries, keeps manual ones")
    check("r.edited == 1" in body("reparse") and '"edited", 1' in body("update"), "an edited entry is left alone by reparse")
    check("to in FIXED_CATS" in body("renameCat"), "no rename onto a fixed name")

    # 8. accounts: a merge moves entries and sums the opening balance; a rename is remembered for new SMS
    a = sqlite3.connect(":memory:")
    a.executescript(SCHEMA + "ALTER TABLE txn ADD account TEXT NOT NULL DEFAULT '';"
                    "CREATE TABLE acct(name TEXT PRIMARY KEY, opening INTEGER NOT NULL DEFAULT 0, type TEXT NOT NULL DEFAULT '', lim INTEGER NOT NULL DEFAULT 0);"
                    "CREATE TABLE acct_alias(key TEXT PRIMARY KEY, name TEXT NOT NULL);")
    a.execute("INSERT INTO txn(sig,kind,amount,date,payee,category,account) VALUES('s|1','expense',100,1,'p','Other','ICICI Card 3005'),('s|2','expense',200,2,'p','Other','ICICI Credit Card 3005')")
    a.execute("INSERT INTO acct (name,opening) VALUES('ICICI Card 3005',-500),('ICICI Credit Card 3005',-300)")
    a.execute("INSERT INTO acct_alias VALUES('ICICI|05','ICICI Credit Card 3005')")
    check("merge(w, from, to)" in body("renameAccount"), "rename merges")
    run(a, "merge", {"to": "ICICI Card", "from": "ICICI Credit Card 3005"})  # what renameAccount's merge() call does
    run(a, "renameAccount", {"to": "ICICI Card", "from": "ICICI Credit Card 3005", "acctKey(from)": "ICICI|05"})
    run(a, "merge", {"to": "ICICI Card", "from": "ICICI Card 3005"})
    check([r[0] for r in a.execute("SELECT DISTINCT account FROM txn")] == ["ICICI Card"], "merge moves every entry")
    check(list(a.execute("SELECT name,opening FROM acct")) == [("ICICI Card", -800)], "merge sums the opening balance")
    check(list(a.execute("SELECT key,name FROM acct_alias")) == [("ICICI|05", "ICICI Card")], "rename is remembered for new SMS")
    check("canon(w, accountOf(" in body("reparse"), "reparse keeps merged names")
    print("cat_check OK")


main()
