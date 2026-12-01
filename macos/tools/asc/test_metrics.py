"""Pins for metrics.py's pure half: the sales TSV Apple returns, the product-type
classes, the day window, the analytics report pick, and the repo snapshot line."""
from __future__ import annotations

import datetime as dt
import gzip

import metrics

HEADER = ("Provider\tProvider Country\tSKU\tDeveloper\tTitle\tVersion\tProduct Type Identifier\tUnits\t"
          "Developer Proceeds\tBegin Date\tEnd Date\tCustomer Currency\tCountry Code\tCurrency of Proceeds\t"
          "Apple Identifier\tCustomer Price\tPromo Code\tParent Identifier\tSubscription\tPeriod\tCategory\t"
          "CMB\tDevice\tSupported Platforms\tProceeds Reason\tPreserved Pricing\tClient\tOrder Type")


def _row(ptype, units, country="IE", device="Desktop", title="M1K3", version="1.1.1", apple_id="6780230835"):
    cols = ["APPLE", "US", "app.m1k3", "Round Tower", title, version, ptype, str(units), "0", "10/19/2026",
            "10/19/2026", "EUR", country, "EUR", apple_id, "0", "", "", "", "", "Productivity", "",
            device, "macOS", "", "", "", ""]
    return "\t".join(cols)


def _gz(text):
    return gzip.compress(text.encode())


def test_a_gzipped_sales_report_parses_to_rows():
    rows = metrics.parse_sales(_gz(HEADER + "\n" + _row("1F", 3) + "\n" + _row("7F", 12) + "\n"))
    assert [r["Product Type Identifier"] for r in rows] == ["1F", "7F"]
    assert rows[0]["Units"] == "3"


def test_an_empty_day_is_no_rows_not_an_error():
    # Apple answers 404 "no report for this date" on a day with nothing; the caller maps that to b"".
    assert metrics.parse_sales(b"") == []
    assert metrics.parse_sales(_gz(HEADER + "\n")) == []


def test_product_types_sort_into_downloads_updates_and_other():
    assert metrics.product_class("1F") == "download"   # Mac app
    assert metrics.product_class("1") == "download"    # iPhone
    assert metrics.product_class("1T") == "download"   # iPad
    assert metrics.product_class("F1") == "download"   # Mac, universal purchase
    assert metrics.product_class("7F") == "update"
    assert metrics.product_class("7") == "update"
    assert metrics.product_class("7T") == "update"
    assert metrics.product_class("3F") == "download"   # redownload counts as a download (that user has it)
    assert metrics.product_class("IA1") == "other"     # an in-app purchase, which M1K3 has none of


def test_a_day_summary_totals_units_by_class_and_platform():
    rows = metrics.parse_sales(_gz("\n".join([
        HEADER, _row("1F", 3), _row("1F", 2, country="US"), _row("7F", 12), _row("1", 1, device="iPhone"),
        _row("7", 4, device="iPhone")])))
    day = metrics.summarise(rows)
    assert day["download"] == 6 and day["update"] == 16 and day["other"] == 0
    assert day["by_platform"] == {"Desktop": {"download": 5, "update": 12}, "iPhone": {"download": 1, "update": 4}}
    assert day["by_country"] == {"IE": 4, "US": 2}   # downloads only; updates say nothing about reach


def test_the_report_is_vendor_wide_so_other_apps_rows_are_dropped():
    # The first live run (2026-10-20) counted 6,282 "updates" in 14 days: Round Tower's other apps
    # share the vendor number, and M1K3 iOS is not even on the store yet.
    rows = metrics.parse_sales(_gz("\n".join([
        HEADER, _row("1F", 3), _row("1", 40, device="iPhone", title="Lexy", apple_id="1234567890"),
        _row("7", 900, device="iPhone", title="Lexy", apple_id="1234567890")])))
    day = metrics.summarise(rows, app_id="6780230835")
    assert day["download"] == 3 and day["update"] == 0
    assert "iPhone" not in day["by_platform"]


def test_the_window_is_the_last_n_full_days_apple_can_have():
    # Daily reports land around 05:00 PT for the previous day; "today" is never asked for.
    days = metrics.report_days(dt.date(2026, 10, 20), 3)
    assert days == [dt.date(2026, 10, 17), dt.date(2026, 10, 18), dt.date(2026, 10, 19)]


def test_the_analytics_report_is_picked_by_name_case_insensitively():
    reports = [{"id": "r1", "attributes": {"name": "App Store Discovery and Engagement", "category": "APP_STORE_ENGAGEMENT"}},
               {"id": "r2", "attributes": {"name": "App Downloads", "category": "APP_USAGE"}}]
    assert metrics.pick_report(reports, "app downloads")["id"] == "r2"
    assert metrics.pick_report(reports, "nothing") is None


def test_a_repo_snapshot_line_is_one_dated_json_object():
    line = metrics.snapshot_line(dt.date(2026, 10, 20), {"stars": 5, "forks": 0, "dmg_downloads": 109,
                                                         "views": 131, "views_uniques": 34})
    assert line.startswith('{"date": "2026-10-20"') and line.endswith("\n")
    assert '"dmg_downloads": 109' in line


def test_release_downloads_count_only_dmg_assets_and_name_each_release():
    releases = [{"tag_name": "2026.10.20", "assets": [{"name": "M1K3.dmg", "download_count": 60},
                                                      {"name": "M1K3.dmg.sha256", "download_count": 9}]},
                {"tag_name": "2026.10.19", "assets": [{"name": "M1K3.dmg", "download_count": 49}]}]
    assert metrics.dmg_downloads(releases) == (109, {"2026.10.20": 60, "2026.10.19": 49})


def test_bots_are_called_out_when_clones_dwarf_views():
    assert metrics.clone_note(clones=7202, views=131) == "clones are mostly CI and bots (7,202 clones vs 131 views)"
    assert metrics.clone_note(clones=40, views=131) == ""


# ── pre-push fold (2026-10-20 review) ────────────────────────────────────────

def test_product_types_are_an_explicit_table_not_letter_stripping():
    for odd in ("1E", "FI1", "1-B", "1FT", "T1", "", None):
        assert metrics.product_class(odd) == "other", odd
    assert metrics.product_class(" 1f ") == "download"
    assert metrics.product_class("F7") == "update"
    assert metrics.product_class("3T") == "download"


def test_short_rows_blank_units_and_refunds_do_not_crash():
    short = HEADER + "\n" + "APPLE\tUS\tapp.m1k3\n"              # DictReader fills the rest with None
    assert metrics.summarise(metrics.parse_sales(_gz(short)))["download"] == 0
    rows = metrics.parse_sales(_gz("\n".join([HEADER, _row("1F", ""), _row("1F", -2), _row("1F", 5)])))
    assert metrics.summarise(rows)["download"] == 3


def test_a_report_without_the_app_column_fails_loudly_instead_of_counting_zero():
    import pytest
    with pytest.raises(SystemExit, match="Apple Identifier"):
        metrics.parse_sales(_gz("Provider\tUnits\nAPPLE\t3\n"))


def test_a_non_gzip_body_fails_with_the_body_shown_and_a_bom_is_fine():
    import pytest
    with pytest.raises(SystemExit, match="not gzip"):
        metrics.parse_sales(b'{"errors": [...]}')
    rows = metrics.parse_sales(gzip.compress(("﻿" + HEADER + "\n" + _row("1F", 1)).encode()))
    assert rows[0]["Provider"] == "APPLE"


def test_a_404_day_is_none_which_parses_to_no_rows():
    assert metrics.parse_sales(None) == []


def test_the_window_is_pacific_not_local():
    # 03:00 in Ireland on the 20th is still the 19th in Cupertino: Apple has not landed the 19th yet.
    now = dt.datetime(2026, 10, 20, 3, 0, tzinfo=dt.timezone.utc)
    assert metrics.pacific_today(now) == dt.date(2026, 10, 19)
    assert metrics.report_days(metrics.pacific_today(now), 1) == [dt.date(2026, 10, 18)]
    assert metrics.report_days(dt.date(2026, 10, 20), 0) == []


def test_gh_paginate_output_is_decoded_document_by_document():
    one = metrics.parse_paginated('{"count": 7, "uniques": 3}')
    assert one == {"count": 7, "uniques": 3}
    assert metrics.parse_paginated('[{"a": 1}]') == [{"a": 1}]
    assert metrics.parse_paginated('[{"a": 1}]\n[{"a": 2}]') == [{"a": 1}, {"a": 2}]
    assert metrics.parse_paginated('[{"a": 1}][{"a": 2}]') == [{"a": 1}, {"a": 2}]
    assert metrics.parse_paginated('{"a": 1}{"a": 2}') == [{"a": 1}, {"a": 2}]
    import pytest
    with pytest.raises(SystemExit, match="nothing"):
        metrics.parse_paginated("  \n")


def test_drafts_and_null_counts_are_skipped_in_dmg_downloads():
    releases = [{"tag_name": "draft", "draft": True, "assets": [{"name": "M1K3.dmg", "download_count": 99}]},
                {"tag_name": "2026.10.20", "assets": [{"name": "M1K3.dmg", "download_count": None}]},
                {"tag_name": "2026.10.19", "assets": [{"name": "M1K3.dmg", "download_count": 4}]}]
    assert metrics.dmg_downloads(releases) == (4, {"2026.10.19": 4})


def test_the_snapshot_keeps_one_line_per_date():
    old = '{"date": "2026-10-19", "stars": 4}\n{"date": "2026-10-20", "stars": 5}\n'
    new = metrics.snapshot_line(dt.date(2026, 10, 20), {"stars": 6})
    merged = metrics.merge_snapshot(old, new)
    assert merged == '{"date": "2026-10-19", "stars": 4}\n{"date": "2026-10-20", "stars": 6}\n'
    assert metrics.merge_snapshot("", new) == new


def test_segment_files_are_safe_names_with_an_index_so_they_never_overwrite():
    assert metrics.segment_filename("App Store Discovery and Engagement", "2026-10-19", 0) == \
        "App-Store-Discovery-and-Engagement-2026-10-19-00.csv"
    assert metrics.segment_filename("a/b", "", 3) == "a-b-undated-03.csv"


# ── first live analytics run (2026-10-21) + the #653 review nits ────────────

def test_the_default_report_is_one_apple_actually_lists():
    # The catalogue names are "App Downloads Standard" / "... Detailed"; plain "App Downloads" does not exist.
    reports = [{"id": "r1", "attributes": {"name": "App Downloads Standard", "category": "COMMERCE"}}]
    assert metrics.pick_report(reports, metrics.DEFAULT_REPORT)["id"] == "r1"


def test_an_instance_date_tolerates_a_time_component():
    assert metrics.instance_date("2026-10-21") == dt.date(2026, 10, 21)
    assert metrics.instance_date("2026-10-21T05:00:00Z") == dt.date(2026, 10, 21)
    assert metrics.instance_date("") is None
    assert metrics.instance_date("soon") is None


def test_segment_files_carry_the_instance_id_so_two_instances_on_a_day_never_collide():
    a = metrics.segment_filename("App Downloads Standard", "2026-10-21", 0, instance="abc123")
    b = metrics.segment_filename("App Downloads Standard", "2026-10-21", 0, instance="def456")
    assert a == "App-Downloads-Standard-2026-10-21-abc123-00.csv" and a != b
    assert metrics.segment_filename("a/b", "", 3) == "a-b-undated-03.csv"


def test_a_corrupt_snapshot_line_is_kept_verbatim_not_fatal():
    old = 'not json at all\n{"date": "2026-10-20", "stars": 5}\n'
    new = metrics.snapshot_line(dt.date(2026, 10, 21), {"stars": 6})
    assert metrics.merge_snapshot(old, new) == 'not json at all\n{"date": "2026-10-20", "stars": 5}\n' + new


# ── retention: cohorts from the Installation + Sessions analytics reports (#919) ──

D = dt.date


def _install(date, download_date, event="Install", dtype="First-time download", n=1, device="iPhone",
             os="iOS 27.2", source="App Store search", territory="US", version="1.3.0"):
    return {"Date": date, "App Name": "M1K3", "App Apple Identifier": "6780230835", "Event": event,
            "Download Type": dtype, "App Version": version, "Device": device, "Platform Version": os,
            "Source Type": source, "Page Type": "No page", "App Download Date": download_date,
            "Territory": territory, "Counts": str(n), "Unique Devices": str(n)}


def _session(date, download_date, n=1, sessions=1, seconds=60, device="iPhone", os="iOS 27.2",
             source="App Store search", territory="US", version="1.3.0"):
    return {"Date": date, "App Name": "M1K3", "App Apple Identifier": "6780230835", "App Version": version,
            "Device": device, "Platform Version": os, "Source Type": source, "Page Type": "No page",
            "App Download Date": download_date, "Territory": territory, "Sessions": str(sessions),
            "Total Session Duration": str(seconds), "Unique Devices": str(n)}


def test_a_cohort_is_first_time_installs_grouped_by_download_date():
    rows = [_install("2026-11-01", "2026-11-01", n=2),
            _install("2026-11-02", "2026-11-01"),                       # same cohort, installed a day later
            _install("2026-11-01", "2026-11-01", dtype="Redownload", n=5),
            _install("2026-11-01", "2026-11-01", dtype="Manual update", n=7),
            _install("2026-11-01", "2026-11-01", dtype="Auto-download", n=4),
            _install("2026-11-01", "2026-11-01", event="Delete", dtype="", n=3),
            _install("2026-11-01", "", n=9)]                             # no download date: no cohort
    assert metrics.cohorts(rows) == {"all": {D(2026, 11, 1): 3}}


def test_a_blank_or_odd_unique_devices_count_is_zero_not_a_crash():
    rows = [_install("2026-11-01", "2026-11-01"), {**_install("2026-11-01", "2026-11-01"), "Unique Devices": ""},
            {**_install("2026-11-01", "2026-11-01"), "Unique Devices": "2.0"}]
    assert metrics.cohorts(rows) == {"all": {D(2026, 11, 1): 3}}


def test_day_k_is_the_date_minus_the_download_date():
    assert metrics.day_offset(_session("2026-11-02", "2026-11-01")) == 1
    assert metrics.day_offset(_session("2026-11-01", "2026-11-01")) == 0
    assert metrics.day_offset(_session("2026-11-15", "2026-11-01")) == 14
    assert metrics.day_offset(_session("2026-11-01", "")) is None
    assert metrics.day_offset(_session("", "2026-11-01")) is None
    act = metrics.activity([_session("2026-11-01", "2026-11-01", n=4), _session("2026-11-02", "2026-11-01", n=1),
                            _session("2026-11-02", "2026-11-01", n=2, territory="IE"),
                            _session("2026-11-02", "", n=50)])
    assert act == {"all": {D(2026, 11, 1): {0: 4, 1: 3}}}


def test_the_day_0_average_session_reads_only_day_0_rows():
    rows = [_session("2026-11-01", "2026-11-01", sessions=2, seconds=100),
            _session("2026-11-03", "2026-11-03", sessions=3, seconds=200),
            _session("2026-11-02", "2026-11-01", sessions=10, seconds=9000)]   # day 1: not day 0
    assert metrics.day0_sessions(rows) == {"all": (300, 5)}


def test_a_young_cohort_is_left_out_of_day_k_not_counted_as_zero():
    cohorts = {D(2026, 11, 1): 10, D(2026, 11, 9): 10}
    act = {D(2026, 11, 1): {0: 8, 1: 2, 7: 1}}           # the 11-09 cohort has no day-1 row yet
    newest = D(2026, 11, 10)
    assert metrics.retention_at(cohorts, act, newest, 0) == (20, 8)   # both are 1+ days old
    assert metrics.retention_at(cohorts, act, newest, 1) == (10, 2)   # 11-09 is one day old: too young
    assert metrics.retention_at(cohorts, act, newest, 7) == (10, 1)
    assert metrics.retention_at(cohorts, act, newest, 14) == (0, 0)   # nobody is 15 days old
    assert metrics.retention_at(cohorts, act, None, 1) == (0, 0)


def test_the_newest_date_is_read_across_both_reports():
    installs = [_install("2026-11-08", "2026-11-08"), _install("", "")]
    sessions = [_session("2026-11-10", "2026-11-02")]
    assert metrics.newest_date(installs, sessions) == D(2026, 11, 10)
    assert metrics.newest_date([], []) is None


def test_deletions_are_bucketed_by_how_old_the_install_was():
    rows = [_install(d, "2026-11-01", event="Delete", dtype="") for d in
            ("2026-11-01", "2026-11-02", "2026-11-07", "2026-11-08", "2026-11-21")]
    rows += [_install("2026-11-02", "", event="Delete", dtype=""),              # no age: not bucketed
             _install("2026-11-02", "2026-11-01")]                              # an install, not a delete
    assert metrics.deletions_by_age(rows) == {"same day": 1, "1-6 days": 2, "7+ days": 2}


def test_os_segments_are_the_platform_major_version():
    assert metrics.os_major("iOS 27.2") == "iOS 27"
    assert metrics.os_major("macOS 27.0") == "macOS 27"
    assert metrics.os_major("iPadOS 26.6.1") == "iPadOS 26"
    assert metrics.os_major("iOS 27") == "iOS 27"
    assert metrics.os_major("") == "?"
    row = _install("2026-11-01", "2026-11-01", device="Desktop", os="macOS 27.3", source="App referrer",
                   territory="IE", version="1.3.0")
    assert metrics.segment_key(row, None) == "all"
    assert metrics.segment_key(row, "os") == "macOS 27"
    assert metrics.segment_key(row, "device") == "Desktop"
    assert metrics.segment_key(row, "version") == "1.3.0"
    assert metrics.segment_key(row, "territory") == "IE"
    assert metrics.segment_key(row, "source") == "App referrer"
    assert metrics.segment_key({**row, "Territory": ""}, "territory") == "?"


def test_cohorts_and_activity_split_by_segment():
    installs = [_install("2026-11-01", "2026-11-01", os="iOS 27.2"), _install("2026-11-01", "2026-11-01", os="iOS 27.0"),
                _install("2026-11-01", "2026-11-01", os="iOS 26.6")]
    sessions = [_session("2026-11-02", "2026-11-01", os="iOS 27.3")]
    assert metrics.cohorts(installs, by="os") == {"iOS 27": {D(2026, 11, 1): 2}, "iOS 26": {D(2026, 11, 1): 1}}
    assert metrics.activity(sessions, by="os") == {"iOS 27": {D(2026, 11, 1): {1: 1}}}


def test_a_day_k_read_inside_apples_restatement_window_is_flagged_settling():
    # Kev, 2026-11-30: show every cohort, flag the ones Apple can still revise (~6 days), don't hide them.
    cohorts = {D(2026, 11, 1): 10, D(2026, 11, 20): 5, D(2026, 11, 26): 3}
    newest = D(2026, 11, 28)
    assert metrics.settling_at(cohorts, newest, 0) == 3    # 11-26's day 0 is 2 days old; 11-20's is 8
    assert metrics.settling_at(cohorts, newest, 1) == 3    # 11-26's day 1 (11-27) is 1 day old
    assert metrics.settling_at(cohorts, newest, 3) == 5    # 11-20's day 3 (11-23) is 5 days old; 11-26 too young
    assert metrics.settling_at(cohorts, newest, 7) == 5    # 11-20's day 7 is 11-27
    assert metrics.settling_at(cohorts, newest, 14) == 0   # 11-01's day 14 (11-15) settled; nobody else is old enough
    assert metrics.settling_at(cohorts, None, 1) == 0


def test_the_printed_report_marks_settling_rows_and_says_why():
    installs = ([_install("2026-11-01", "2026-11-01")] * 4 + [_install("2026-11-07", "2026-11-07")] * 2
                + [_install("2026-11-10", "2026-11-10")])               # both reports run to 11-10
    sessions = [_session("2026-11-10", "2026-11-01")]
    s = metrics.retention_summary(installs, sessions)
    day = {r["k"]: r for r in s["retention"]}
    assert day[1]["settling"] == 2 and day[7]["settling"] == 4     # newest 11-10: 11-07's day 1, 11-01's day 7
    assert day[14]["settling"] == 0
    text = "\n".join(metrics.format_retention(s))
    day1 = next(ln for ln in text.splitlines() if "day  1" in ln)
    assert "2 settling" in day1
    assert "settling" not in next(ln for ln in text.splitlines() if "day 14" in ln)
    assert "6 days" in text                                         # the footnote says what settling means


def test_the_retention_summary_reads_both_reports_end_to_end():
    installs = ([_install("2026-11-01", "2026-11-01")] * 6 + [_install("2026-11-01", "2026-11-01", os="iOS 26.6")] * 4
                + [_install("2026-11-09", "2026-11-09", device="Desktop", os="macOS 27.2", source="App referrer",
                            territory="IE")] * 2
                + [_install("2026-11-01", "2026-11-01", event="Delete", dtype="")])
    sessions = ([_session("2026-11-01", "2026-11-01", n=6, sessions=6, seconds=480),
                 _session("2026-11-01", "2026-11-01", n=4, sessions=4, seconds=40, os="iOS 26.6"),
                 _session("2026-11-02", "2026-11-01", n=2), _session("2026-11-10", "2026-11-09", n=2, device="Desktop",
                                                                     os="macOS 27.2")])
    s = metrics.retention_summary(installs, sessions, by="os")
    assert s["newest"] == "2026-11-09" and s["installs"] == 12      # the report that ends first
    assert s["by_source"] == {"App Store search": 10, "App referrer": 2}
    assert s["by_device"] == {"iPhone": 10, "Desktop": 2}
    assert s["by_territory"] == {"US": 10, "IE": 2}
    assert s["deletions"] == {"same day": 1}
    day = {r["k"]: r for r in s["retention"]}
    assert (day[0]["cohort"], day[0]["returned"]) == (10, 10)       # 11-09 is day 0 of the installs report
    assert (day[1]["cohort"], day[1]["returned"]) == (10, 2)        # so it is too young for day 1 as well
    assert day[14]["cohort"] == 0 and day[14]["pct"] is None
    assert s["day0_avg_session_s"] == 52.0                           # 520 s over 10 sessions
    seg = {r["segment"]: r for r in s["segments"]}
    assert [r["segment"] for r in s["segments"]] == ["iOS 27", "iOS 26", "macOS 27"]   # by installs
    assert seg["iOS 27"]["day1_pct"] == 2 / 6 * 100
    assert seg["iOS 26"]["day1_pct"] == 0.0 and seg["iOS 26"]["day0_avg_session_s"] == 10.0
    assert seg["macOS 27"]["day1_pct"] is None and seg["macOS 27"]["day0_avg_session_s"] is None


def test_segments_keep_the_top_8_by_installs():
    installs = [_install("2026-11-01", "2026-11-01", territory=f"T{i}", n=i + 1) for i in range(10)]
    s = metrics.retention_summary(installs, [], by="territory")
    assert [r["segment"] for r in s["segments"]] == [f"T{i}" for i in range(9, 1, -1)]
    assert metrics.retention_summary(installs, [])["segments"] == []


def test_the_printed_report_carries_the_opt_in_caveat():
    s = metrics.retention_summary([_install("2026-11-01", "2026-11-01")], [_session("2026-11-02", "2026-11-01")],
                                  by="os")
    text = "\n".join(metrics.format_retention(s))
    assert "opted-in" in text and "approximate" in text and "ratios" in text
    day14 = next(ln for ln in text.splitlines() if "day 14" in ln)
    assert day14.rstrip().endswith("n/a")                             # no cohort is 15 days old
    assert "iOS 27" in text


def test_report_rows_are_read_from_that_reports_segment_files_only(tmp_path):
    head = "Date\tEvent\tUnique Devices\n"
    (tmp_path / metrics.segment_filename(metrics.INSTALLS_REPORT, "2026-11-01", 0, "a")).write_text(
        head + "2026-11-01\tInstall\t1\n")
    (tmp_path / metrics.segment_filename(metrics.INSTALLS_REPORT, "2026-11-02", 0, "b")).write_text(
        "﻿" + head + "2026-11-02\tDelete\t2\n")
    (tmp_path / metrics.segment_filename(metrics.SESSIONS_REPORT, "2026-11-01", 0, "c")).write_text(
        "Date\tSessions\n2026-11-01\t9\n")
    rows = metrics.read_report_rows(tmp_path, metrics.INSTALLS_REPORT)
    assert [(r["Date"], r["Event"]) for r in rows] == [("2026-11-01", "Install"), ("2026-11-02", "Delete")]
    assert len(metrics.read_report_rows(tmp_path, metrics.SESSIONS_REPORT)) == 1


def test_territory_shares_are_of_all_installs_not_of_the_top_ten_shown():
    installs = [_install("2026-11-01", "2026-11-01", territory=f"T{i:02d}") for i in range(20)]
    text = "\n".join(metrics.format_retention(metrics.retention_summary(installs, [])))
    assert "T00 1 (5%)" in text and "(10%)" not in text


# ── first live retention run (2026-11-29): instances overlap ────────────────

def test_overlapping_instances_keep_each_dates_newest_restatement():
    # Each DAILY instance restates the trailing ~6 days, and later ones revise them upward (live:
    # 11-14's sessions read 5, 6, then 7 devices). Summing instances counted most rows six times.
    tagged = [("2026-11-15-a", {"Date": "2026-11-14", "Unique Devices": "5"}),
              ("2026-11-15-a", {"Date": "2026-11-15", "Unique Devices": "1"}),
              ("2026-11-16-b", {"Date": "2026-11-14", "Unique Devices": "6"}),
              ("2026-11-17-c", {"Date": "2026-11-14", "Unique Devices": "4"}),   # several rows for one date,
              ("2026-11-17-c", {"Date": "2026-11-14", "Unique Devices": "3"}),   # all from the newest instance
              ("2026-11-17-c", {"Date": "2026-11-16", "Unique Devices": "2"})]
    rows = metrics.latest_restatement(tagged)
    assert sorted((r["Date"], r["Unique Devices"]) for r in rows) == [
        ("2026-11-14", "3"), ("2026-11-14", "4"), ("2026-11-15", "1"), ("2026-11-16", "2")]


def test_reading_a_dir_counts_a_date_once_even_when_instances_overlap(tmp_path):
    head = "Date\tEvent\tUnique Devices\n"
    name = metrics.INSTALLS_REPORT
    (tmp_path / metrics.segment_filename(name, "2026-11-15", 0, "aaa")).write_text(head + "2026-11-14\tInstall\t5\n")
    (tmp_path / metrics.segment_filename(name, "2026-11-16", 0, "bbb")).write_text(
        head + "2026-11-14\tInstall\t6\n2026-11-15\tInstall\t1\n")
    (tmp_path / metrics.segment_filename(name, "2026-11-16", 1, "bbb")).write_text(head + "2026-11-14\tDelete\t2\n")
    rows = metrics.read_report_rows(tmp_path, name)
    assert sorted((r["Date"], r["Event"], r["Unique Devices"]) for r in rows) == [
        ("2026-11-14", "Delete", "2"), ("2026-11-14", "Install", "6"), ("2026-11-15", "Install", "1")]


# ── pre-push fold (2026-11-29 review) ────────────────────────────────────────

def test_odd_counts_are_zero_not_a_crash():
    for odd in ("inf", "-inf", "nan", "abc", None, " 3 "):
        assert metrics.cohorts([{**_install("2026-11-01", "2026-11-01"), "Unique Devices": odd}]) in (
            {"all": {D(2026, 11, 1): 0}}, {"all": {D(2026, 11, 1): 3}}), odd


def test_cohorts_age_against_the_report_that_ends_first():
    # Sessions lagging a day behind installs must not make yesterday's cohort look a day older.
    installs = [_install("2026-11-01", "2026-11-01"), _install("2026-11-10", "2026-11-09")]
    sessions = [_session("2026-11-09", "2026-11-01")]
    s = metrics.retention_summary(installs, sessions)
    assert s["newest"] == "2026-11-09"
    assert {r["k"]: r["cohort"] for r in s["retention"]}[1] == 1     # 11-09's cohort is not yet a day old


def test_os_and_version_segments_say_a_device_can_move_between_them():
    installs = [_install("2026-11-01", "2026-11-01")]
    for by in ("os", "version"):
        text = "\n".join(metrics.format_retention(metrics.retention_summary(installs, [], by=by)))
        assert "updated" in text, by
    for by in ("device", "territory", "source", None):
        text = "\n".join(metrics.format_retention(metrics.retention_summary(installs, [], by=by)))
        assert "updated" not in text, by


def test_a_sibling_report_whose_name_extends_this_one_is_not_read(tmp_path):
    head = "Date\tSessions\n"
    (tmp_path / metrics.segment_filename(metrics.SESSIONS_REPORT, "2026-11-01", 0, "a")).write_text(head + "2026-11-01\t1\n")
    (tmp_path / metrics.segment_filename(metrics.SESSIONS_REPORT + " Detailed", "2026-11-01", 0, "b")).write_text(
        head + "2026-11-01\t9\n")
    assert [r["Sessions"] for r in metrics.read_report_rows(tmp_path, metrics.SESSIONS_REPORT)] == ["1"]


def test_two_instances_on_one_processing_date_are_flagged(tmp_path, capsys):
    # Which of the two is newer can't be read off an instance id, so say so instead of guessing quietly.
    head = "Date\tEvent\tUnique Devices\n"
    for inst in ("aaa", "bbb"):
        (tmp_path / metrics.segment_filename(metrics.INSTALLS_REPORT, "2026-11-16", 0, inst)).write_text(
            head + "2026-11-14\tInstall\t1\n")
    metrics.read_report_rows(tmp_path, metrics.INSTALLS_REPORT)
    assert "2026-11-16" in capsys.readouterr().err
    metrics.read_report_rows(tmp_path / "nothing-here", metrics.INSTALLS_REPORT)
    assert capsys.readouterr().err == ""
