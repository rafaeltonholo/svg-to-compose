# SVG to Compose

[![Built with KMP](https://img.shields.io/badge/Built_with_KMP-gray?logo=kotlin)](https://kotlinlang.org/docs/multiplatform.html)
[![SVG to Compose Latest version](https://img.shields.io/maven-central/v/dev.tonholo.s2c/svg-to-compose?display_name=tag&label=svg-to-compose&logo=apachemaven)](https://central.sonatype.com/artifact/dev.tonholo.s2c/svg-to-compose)
[![LICENSE](https://img.shields.io/github/license/rafaeltonholo/svg-to-compose)](../LICENSE)

A command-line tool to convert SVG or an Android Vector Drawable (AVG) to
Android Jetpack Compose Icons.

## Table of content

- [Why?](#why)
- [Platform support](#platform-support)
- [Installation](#installation)
- [External dependencies](#external-dependencies)
- [Using the command-line tool](#using-the-command-line-tool)
- [Output modes](#output-modes)
- [Result Examples](#result-examples)

## Why?

We usually use Android Vector drawables to display icons on Android apps.

With the addition of Jetpack Compose, we don't use XML to write views, and we
can use all the power of Kotlin to speed up the view development process.

With that in mind, what if we could also avoid using our old approach to import
icons to our project, and now rely on `ImageVector`s and creating the icons
using Kotlin, following the same approach made for all Material Icons, from
Google.

There are existing plugins available, but they usually don't optimize the svg
before converting it to Jetpack Compose Icons.

This command-line tool adds that functionality.

## Platform support

| Platform           | With optimization | Without optimization |
|--------------------|:-----------------:|:--------------------:|
| macOS Arm64        |         ✅         |          ✅           |
| macOS x64          |         ✅         |          ✅           |
| Linux x64          |         ✅         |          ✅           |
| Windows (mingwX64) |         ✅         |          ✅           |
| Windows (WSL)      |         ✅         |          ✅           |

## Installation

This CLI tool relies
on [Kotlin Native](https://kotlinlang.org/docs/native-overview.html) to parse
the SVG/AVD file, thus we need the binaries to be able to run it.
There are two ways to achieve this:

1. Download the s2c script from this repository and save it in your preferred
   folder, or
2. Cloning the project.

The script will take care of downloading or building the native binaries.

After downloading the script or cloning the project:

1. Give execution permission to the script:

```console
chmod +xw s2c
```

2. If you want to run the script from anywhere, you might need to add it to your
   path, in your `~/.bashrc`, `~/.zshrc`,
   `~/.zshenv`, or `~/.profile`:

```shell
export PATH=<s2c path>:$PATH
```

Replacing `<s2c path>` to the folder's path where you stored the script

### External Dependencies

This script relies on the following tools to perform the **optimization**:

- [SVGO](https://github.com/svg/svgo): Optimizes the SVG reducing the paths.

```console
npm -g install svgo
```

- [Avocado](https://github.com/alexjlockwood/avocado): Optimizes Android
  VectorDrawable and AnimatedVectorDrawable
  xml files.

```console
npm -g install avocado
```

> [!IMPORTANT]
> If you don't want to optimize the SVG before converting it, you can just
> disable the optimization using the parameter `-opt` or `--optimize` passing
> `false`.
>
> Optimization is enabled by default.

## Using the command-line tool

Help for advance usage:

```console
s2c --help
```

Help output:

```console
Usage: s2c [<options>] <path>

Options:
  -v, --version                                           Show this CLI version and exit
* -p, --package=<text>                                    Specify icons' package. This will replace package at the top of the icon file
* -t, --theme=<text>                                      Specify project's theme name. This will take place in the Icon Preview composable function and in
                                                          the ImageVector Builder's names.
* -o, --output=<text>                                     output filename; if no .kt extension specified, it will be automatically added. In case of the
                                                          input is a directory, output MUST also be a directory.
  -opt, --optimize=true|false                             Enable SVG/AVG optimization before parsing to Jetpack Compose icon. The optimization process uses
                                                          the following programs: svgo, avocado from NPM Registry (default: true)
  -rt, --receiver-type=<text>                             Adds a receiver type to the Icon definition. This will generate the Icon as a extension of the
                                                          passed argument.
                                                          E.g.: s2c <args> -o MyIcon.kt -rt Icons.Filled my-icon.svg will creates the Compose Icon:
                                                          val Icons.Filled.MyIcon: ImageVector.
  --add-to-material                                       Add the icon to the Material Icons context provider.
  --debug                                                 Enable debug log.
  --verbose                                               Enable verbose log.
  --stacktrace                                            Print the stacktrace when an error happens.
  -np, --no-preview                                       Removes the preview function from the file.
  --kmp=true|false                                        Ensures the output is compatible with KMP. (default: false)
  --make-internal                                         Mark the icon as internal
  --minified                                              Remove all comments explaining the path logic creation and inline all method parameters.
  -r, --recursive                                         Enables parsing of all files in the input directory, including those in subdirectories up to a
                                                          maximum depth of 10
  --recursive-depth, --depth=<int>                        The depth level for recursive file search within directory. The default value is 10. (default:
                                                          10)
  --silent                                                Enable silent run mode. This will suppress all the output logs this CLI provides. Cannot be
                                                          combined with --json.
  --exclude=<text>                                        A regex used to exclude some icons from the parsing.
  --indent-size=<int>                                     Number of indent characters per level in generated code. Overrides .editorconfig if specified.
  --indent-style=(space|tab)                              Indentation style for generated code: 'space' or 'tab'. Overrides .editorconfig if specified.
  --no-editorconfig                                       Disable .editorconfig resolution. Uses default formatting unless --indent-size or --indent-style
                                                          are specified.
  --template=<text>                                       Path to an s2c.template.toml file for output customization. When omitted, auto-discovers by
                                                          walking up from the output directory.
  --no-template                                           Disable auto-discovery of s2c.template.toml files.
  --map-icon-name-from-to, --from-to, --rename=<text>...  Replace the icon's name first value of this parameter with the second. This is useful when you
                                                          want to remove part of the icon's name from the output icon.

                                                          For example, running the following command:
                                                          ╭────────────────────────────────────────────╮
                                                          │    s2c <args> \                            │
                                                          │        -o ./my-app/src/my/pkg/icons \      │
                                                          │        -rt Icons.Filled \                  │
                                                          │        --map-icon-name-from-to "_filled" ""│
                                                          │        ./my-app/assets/svgs                │
                                                          ╰────────────────────────────────────────────╯

                                                          An icon named bright_sun_filled.svg will create a ImageVector named BrightSun.
  -h, --help                                              Show this message and exit

Arguments:
  <path>  file *.svg | *.xml | directory
```

Convert an SVG to a Compose Icon:

```console
s2c -o OutputIconFile.kt \
    -p your.app.package.icon \
    -t your.app.package.theme.YourAppComposeTheme \
    input.svg
```

Convert an Android Drawable Vector to a Compose Icon:

```console
s2c -o OutputIconFile.kt \
  -p your.app.package.icon \
  -t your.app.package.theme.YourAppComposeTheme \
  input.xml
```

Convert all SVGs and Android Drawable Vectors within a directory to Compose
Icons:

```console
s2c -o /my/desired/directory \
  -p your.app.package.icon \
  -t your.app.package.theme.YourAppComposeTheme \
  /my/svg/or/xml/directory
```

> [!WARNING]
> If the input path is a directory and the output is not a directory,
> the CLI will not parse any icon and will finish the execution with an error.

Disabling SVG optimization:

```console
s2c -o OutputIconFile.kt \
  -p your.app.package.icon \
  -t your.app.package.theme.YourAppComposeTheme \
  --optimize false \
  input.svg
```

> [!IMPORTANT]
> If you don't specify the full qualifier of the Theme, you'll need to add the
> import it later.

## Output modes

The CLI reports a run in one of four ways. It picks the mode from where its
output goes, and you can override that with flags.

| Mode       | When it is used                                            | What you get                                                           |
|------------|------------------------------------------------------------|------------------------------------------------------------------------|
| Dashboard  | Default, when the output is an interactive terminal         | Live progress bar, ETA, throughput, current file, recent files          |
| Plain text | When the output is piped or redirected, or with `--no-tui`  | One line per event, prefixed with `[INFO]`, `[OK]`, `[FAIL]`, `[DONE]`  |
| JSON       | With `--json`                                               | One JSON object per line (JSONL), nothing else on stdout                |
| Silent     | With `--silent`                                             | No output at all                                                        |

### Dashboard

When `s2c` writes to an interactive terminal, it shows a live dashboard with
the overall progress, the elapsed time, an ETA, the throughput, the file being
converted, and the files that finished recently. In a batch run, press `h` to
collapse or expand the header. Press `Ctrl+C` to stop the run.

A single file gets a shorter view: the header, the conversion steps, and one
completion line. There is no progress bar and no recent files list.

When the run ends, the dashboard prints a summary with the counters and, if
anything failed, the failures grouped by error code.

### Plain text

`s2c` switches to plain text when its output is not a terminal, which is what
happens in CI or when you pipe it into another command. Add `--no-tui` to force
plain text in an interactive terminal.

```console
[INFO] svg-to-compose v3.0.0
[INFO] Input: ./icons | Output: ./output | Files: 3 | Optimize: on
[OK]   first.svg (12ms)
[OK]   second.svg (9ms)
[FAIL] broken.svg - FailedToParseIconError: not-a-number is not a Number
[DONE] 2 succeeded, 1 failed (0s, 12.8 icons/sec)
```

Only failed files start with `[FAIL]`, so you can filter them:

```console
s2c <args> ./icons | grep '^\[FAIL\]'
```

### JSON

`--json` prints one JSON object per line and implies `--no-tui`. Nothing else
is written to standard output, so the stream stays parseable.

```console
s2c --json \
  -o ./output \
  -p your.app.package.icon \
  -t your.app.package.theme.YourAppComposeTheme \
  ./icons \
  | jq -r 'select(.event == "file_complete" and .status == "failed") | .file'
```

See the [JSON output event schema](../docs/JSON_OUTPUT.md) for every event and
field.

### Silent

`--silent` suppresses all output, including the dashboard. Files are still
converted, the run log is still written, and the exit status still tells you
whether the run worked.

You cannot use `--silent` together with `--json`. The CLI stops with a usage
error, because silent means no output and JSON means output.

### Logs and error reports

A run that processes at least one file writes a log file under `.s2c/logs`.
Use `--log-dir <directory>` to put it somewhere else.

When a file fails, the CLI also saves an error report named
`s2c-errors-<timestamp>.log` in the current directory and shows a pre-filled
GitHub issue URL. The report contains the run configuration and the failure
messages, not your SVG content. In the dashboard you can press `c` to copy the
report to the clipboard.

If the report already exists, the CLI tries `s2c-errors-<timestamp>-1.log`,
then `s2c-errors-<timestamp>-2.log`, and so on until it finds an unused name.

The exit status is non-zero when any file fails, in every mode.

## Result Examples

### Simple SVG file

#### Without optimization

Command:

```console
./s2c -o <app path>/app/src/main/java/dev/tonholo/composeicons/ui/icon/ShieldSolid.kt \
      -p dev.tonholo.composeicons.ui.icon \
      --theme dev.tonholo.composeicons.ui.theme.ComposeIconsTheme \
      -opt=false \
      <parent-path>/shield-halved-solid.svg
```

Input
file: ![shield-halved-solid.svg](https://raw.githubusercontent.com/rafaeltonholo/svg-to-compose/refs/heads/main/samples/svg/shield-halved-solid.svg)

Output
file: [ShieldSolid.nonoptimized.kt](https://raw.githubusercontent.com/rafaeltonholo/svg-to-compose/refs/heads/main/samples/ShieldSolid.svg.nonoptimized.kt)

#### With optimization

Command:

```console
./s2c -o <app path>/app/src/main/java/dev/tonholo/composeicons/ui/icon/ShieldSolid.kt \
      -p dev.tonholo.composeicons.ui.icon \
      --theme dev.tonholo.composeicons.ui.theme.ComposeIconsTheme \
      -opt=true \
      <parent-path>/shield-halved-solid.svg
```

Input
file: ![shield-halved-solid.svg](https://raw.githubusercontent.com/rafaeltonholo/svg-to-compose/refs/heads/main/samples/svg/shield-halved-solid.svg)

Output
file: [ShieldSolid.svg.optimized.kt](https://raw.githubusercontent.com/rafaeltonholo/svg-to-compose/refs/heads/main/samples/ShieldSolid.svg.optimized.kt)

### Complex SVG file

#### Without optimization

Command:

```console
./s2c -o <app path>/app/src/main/java/dev/tonholo/composeicons/ui/icon/Illustration.kt \
      -p dev.tonholo.composeicons.ui.icon \
      --theme dev.tonholo.composeicons.ui.theme.ComposeIconsTheme \
      -opt=false \
      <parent-path>/illustration.svg
```

Input
file: ![illustration.svg](https://raw.githubusercontent.com/rafaeltonholo/svg-to-compose/refs/heads/main/samples/svg/illustration.svg)

Output
file: [Illustration.svg.nonoptimized.kt](https://raw.githubusercontent.com/rafaeltonholo/svg-to-compose/refs/heads/main/samples/Illustration.svg.nonoptimized.kt)

#### With optimization

Command:

```console
./s2c -o <app path>/app/src/main/java/dev/tonholo/composeicons/ui/icon/Illustration.kt \
      -p dev.tonholo.composeicons.ui.icon \
      --theme dev.tonholo.composeicons.ui.theme.ComposeIconsTheme \
      -opt=true \
      <parent-path>/illustration.svg
```

Input
file: ![illustration.svg](https://raw.githubusercontent.com/rafaeltonholo/svg-to-compose/refs/heads/main/samples/svg/illustration.svg)

Output
file: [Illustration.svg.optimized.kt](https://raw.githubusercontent.com/rafaeltonholo/svg-to-compose/refs/heads/main/samples/Illustration.svg.optimized.kt)

# License

This software is released under the terms of
the [MIT license](https://github.com/rafaeltonholo/svg-to-compose/blob/main/LICENSE).
