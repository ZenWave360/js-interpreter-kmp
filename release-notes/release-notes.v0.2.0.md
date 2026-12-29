# js-interpreter-kmp 0.2.0

- Fix: a member access keeps the error thrown by its base or its index. `bad().x` and `bad()[i]` fail with the error of `bad()`, not with `cannot read properties of null`.
- Releases are also published to `https://www.zenwave360.io/maven-releases/`.

No API changes.
