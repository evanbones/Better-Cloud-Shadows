# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.4.4] - 2026-12-14

### Fixed

- Performance improvements.

## [1.4.3] - 2026-12-13

### Fixed

- Ground under glass and glass panes no longer skips cloud shadows.

## [1.4.2] - 2026-10-17

### Fixed

- Fixed shadow flickering on LOD chunks with Voxy/Roxy.

## [1.4.1] - 2026-10-16

### Fixed

- Fixed cloud shadows not rendering when another mod enables stencil on the main framebuffer (e.g. Supplementaries).

## [1.4.0] - 2026-10-16

### Fixed

- Fixed lag when quickly moving across chunks.

## [1.3.9] - 2026-10-12

### Changed

- Performance improvements.

## [1.3.8] - 2026-10-11

### Fixed

- Properly fix z-fighting with shadows.

## [1.3.7] - 2026-10-11

### Fixed

- Fixed memory leak.

## [1.3.6] - 2026-10-10

### Fixed

- Fixed z-fighting with powder snow.

## [1.3.5] - 2026-09-30

### Changed

- Cloud shadows now follow skylight into ravines and caves, instead of cutting off at a hard line.
- Default shadow strength is now 1.0.

## [1.3.4] - 2026-09-27

### Changed

- More adjustments to shadow visuals.
- Code cleanups.

## [1.3.3] - 2026-09-26

### Fixed

- Adjusted shadows under leaves and other translucent blocks.
- Performance improvements.

## [1.3.2] - 2026-09-25

### Fixed

- Performance improvements.
- Prevented cloud shadows from appearing underground.

## [1.3.1] - 2026-09-25

### Fixed

- Fixed Void Water incompatibility.

## [1.3.0] - 2026-09-24

### Added

- Block light now affects cloud shadows (including LambDynLights support).

## [1.2.0] - 2026-09-22

### Added

- Added Cloud Tweaks support.

## [1.1.0] - 2026-09-22

### Added

- Added jvn's Cirrus support: cloud shadows are cast under its cloud layers.

### Fixed

- Fast clouds no longer cast shadows as though they were four blocks thick.

## [1.0.1] - 2026-09-21

### Fixed

- Fixed state leaks.

## [1.0.0] - 2026-09-20

- Initial release.