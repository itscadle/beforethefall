"use strict";

// Optional browser-script regression test: node --test web/site/src/test/js/log-timezone.test.cjs
// Exercises the actual Alpine profile and chart entry points without any dependency or server.
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { join } = require("node:path");
const vm = require("node:vm");

const script = readFileSync(join(__dirname, "../../main/resources/static/js/log.js"), "utf8");

async function profile(zone, instant) {
  process.env.TZ = zone;
  class TestDate extends Date {
    static now() { return Date.parse(instant); }
  }
  const milestones = [
    { label: "Skills at 99", value: "25 of 25" },
    { label: "Quests complete", value: "4 of 190" },
    { label: "Bosses defeated", value: "2" },
    { label: "Time played", value: "3 h" },
    { label: "Last seen", value: instant },
    { label: "Missing", value: "—" },
    { label: "Invalid", value: "2026-99-99T01:00:00Z" },
    { label: "Date only", value: "2026-12-31" },
  ];
  const raw = { name: "test", joinedAt: instant, milestones, mode: "main" };
  const responses = {
    "/api/v1/players/test": raw,
    "/api/v1/players/test/skills": { items: [] },
    "/api/v1/players/test/bosses": { items: [] },
    "/api/v1/players/test/quests?status=all": { items: [{ name: "Test", status: "complete", completedAt: instant }] },
    "/api/v1/players/test/events?pageSize=30": { items: [{ id: 1, type: "quest", occurredAt: instant }] },
    "/api/v1/players/test/dungeoneering": { items: [] },
  };
  const window = {
    VOID_SKILLS: [],
    voidAvailableWorld: () => 1,
    voidWorldWeb: () => Promise.resolve(""),
    voidWorldJson: path => Promise.resolve(responses[path]),
    voidFmt: String,
    voidFloorRow: row => row,
  };
  vm.runInNewContext(script, { window, Date: TestDate });
  const app = window.logApp();
  app.profileName = "test";
  app.loadProfile("test");
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(app.profileMissing, false);
  assert.equal(raw.milestones[4].value, instant, "API value must not be changed");
  for (const i of [0, 1, 2, 3, 5, 6, 7]) assert.equal(app.profile.milestones[i].value, milestones[i].value);
  return app;
}

for (const [zone, instant, short, exact, week, month, year] of [
  ["America/New_York", "2026-12-31T04:28:00Z", "30 Dec 2026", /December 30, 2026.*11:28 PM.*GMT-5/, "Wed 30 Dec", "30 Dec", "Dec 2026"],
  ["America/New_York", "2027-01-01T04:28:00Z", "31 Dec 2026", /December 31, 2026.*11:28 PM.*GMT-5/, "Thu 31 Dec", "31 Dec", "Dec 2026"],
  ["America/New_York", "2026-07-01T03:28:00Z", "30 Jun 2026", /June 30, 2026.*11:28 PM.*GMT-4/, "Tue 30 Jun", "30 Jun", "Jun 2026"],
  ["UTC", "2027-01-01T04:28:00Z", "1 Jan 2027", /January 1, 2027.*4:28 AM.*GMT/, "Fri 1 Jan", "1 Jan", "Jan 2027"],
  ["Asia/Tokyo", "2026-12-31T16:28:00Z", "1 Jan 2027", /January 1, 2027.*1:28 AM.*GMT\+9/, "Fri 1 Jan", "1 Jan", "Jan 2027"],
]) {
  test(zone + " " + instant, async () => {
    const app = await profile(zone, instant);
    assert.equal(app.profile.joined, short);
    assert.equal(app.profile.quests[0].date, short);
    assert.equal(app.profile.events[0].date, short);
    assert.match(app.profile.events[0].exact, exact);
    assert.equal(app.profile.milestones[4].value, app.profile.events[0].exact);
    for (const [range, label] of [["week", week], ["month", month], ["year", year], ["all", year]]) {
      app.xpRange = range;
      assert.equal(app.xpChartData.stamp, label);
      assert.equal(app.xpChartData.xlabels.at(-1).label, label);
    }
  });
}

test("local synthetic calendar days remain unique through both DST transitions", async () => {
  for (const instant of ["2026-03-09T04:30:00Z", "2026-11-02T05:30:00Z"]) {
    const app = await profile("America/New_York", instant);
    const dates = app.profile.xpHistory.map(day => new Date(day.t).toDateString());
    assert.equal(new Set(dates).size, 730);
    for (let i = 1; i < dates.length; i++) {
      const next = new Date(app.profile.xpHistory[i-1].t);
      next.setDate(next.getDate() + 1);
      assert.equal(dates[i], next.toDateString());
    }
  }
});