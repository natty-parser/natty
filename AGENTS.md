# Conventions

- Add a Javadoc `@since <version>` tag to every new public class or new public method, naming the
  version it will first ship in (the current `<version>` in the root `pom.xml`, with `-SNAPSHOT`
  dropped).

## Tests

- Some developers set `skipTests=true` (or similar) in their own `~/.m2/settings.xml`, which
  silently skips tests for every Maven build on their machine, not just this repo's. Passing
  `-DskipTests=true` yourself is fine when you only need to check that something compiles, but
  whenever you actually want tests to run, pass `-DskipTests=false -Dmaven.test.skip=false`
  explicitly, to override any such personal default — otherwise they silently don't run at all,
  and you'll wrongly read that as a pass.
- Run tests focused on the module you changed, not the whole reactor: `-am` also runs the tests of
  every upstream module. Install the upstream modules without tests first, then test only the
  module itself:
  `mvn -q -pl <module> -am install -DskipTests=true` followed by
  `mvn -pl <module> verify -DskipTests=false -Dmaven.test.skip=false` (add `-Dtest=SomeTest` to
  narrow it further).
