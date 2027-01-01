# Release notes

Notable changes per version, newest first. Dependency and build plugin updates are not listed.
For versions before 1.1.5, see the [version overview](README.md#versions) and the
[GitHub releases](https://github.com/natty-parser/natty/releases).

## 1.1.5 (unreleased)

### Added

- Hours followed by minutes are combined into one relative time: `in 1 hour 45 minutes`,
  `in 1 hour and 45 minutes`, `in 1 hr 45 mins`. Previously everything after the hour was ignored.
  ([#153](https://github.com/natty-parser/natty/issues/153),
  [#162](https://github.com/natty-parser/natty/pull/162))
- `Parser` constructors that accept a `Clock`, or a fixed 'now' and zone id as strings, to make the
  reference time configurable.

### Changed

- `DateGroup#getParseLocations()` can contain two new keys: `single_unit_range` and
  `compound_relative_time`. Code that iterates over all keys may need to take these into account.
  ([#162](https://github.com/natty-parser/natty/pull/162))
- A day of the month on its own is only recognized when preceded by `the`, as in `the twentieth` or
  `on the 20th`. ([#149](https://github.com/natty-parser/natty/issues/149))

### Fixed

- Exception when parsing short time spans such as `20 seconds`.
  ([#149](https://github.com/natty-parser/natty/issues/149))
- Exception when the amount of a time span is too large, as in `in 99999999999 minutes`. Such a span
  is now ignored, and other dates in the text are still found.
  ([#162](https://github.com/natty-parser/natty/pull/162))
