# Róża Edge

Róża Edge is a new implementation of [Róża][1], a framework for automatically
refactoring test code.

## Run the application locally

From the repository root, start Róża Edge with JDK 25. Gradle builds the
frontend and starts the backend. Open [Róża Edge][2] in your browser.

```sh
./gradlew :backend:bootRun
```

## Develop the frontend

For each frontend task, choose Gradle or npm. Run Gradle from the repository
root and let it manage Node.js 24. To use npm directly, install Node.js 24
and run the npm commands from `frontend/`.

Gradle installs dependencies automatically before other frontend tasks. Use
this command to install just the dependencies from the lockfile.

```sh
./gradlew frontendInstall
```

With npm, install dependencies before the first run and after lockfile changes.

```sh
npm ci --no-audit --no-fund
```

[Start the application locally][3] and leave it running. In a second terminal,
start Vite with Gradle and open the URL it prints. Vite reloads the frontend
as you save changes.

```sh
./gradlew frontendDev
```

With npm, start Vite directly to get the same hot reload behavior.

```sh
npm run dev
```

## Generate API types

Export the backend's [OpenAPI description][4] to `backend/build/openapi.json`.
Gradle does this automatically when generating types. Run this step yourself
before generating types with npm.

```sh
./gradlew :backend:generateOpenApiDocs
```

Gradle generates TypeScript types before `frontendDev`, `frontendBuild` and
`frontendTest`. `bootRun` refreshes them at startup but does not watch for API
changes. After a change, use this task to update the types without restarting.

```sh
./gradlew frontendGenerate
```

With npm, generate the types from the latest OpenAPI export.

```sh
npm run generate
```

## Build the project

Build all modules, package the application and run the project checks.

```sh
./gradlew build
```

Run this optional step before a build to remove Gradle's build directories.

```sh
./gradlew clean
```

Check TypeScript types and bundle the frontend with Vite. Gradle runs this
task automatically during `bootRun`, `bootJar`, `check` and `build`.

```sh
./gradlew frontendBuild
```

With npm, check the types and write the production build to `frontend/dist/`.

```sh
npm run build
```

## Package and run the application

Package the engine, backend and frontend into one executable JAR. The full
build runs this task automatically.

```sh
./gradlew :backend:bootJar
```

Run the packaged application with Java 25 from the repository root.

```sh
java -jar backend/build/libs/roza-edge.jar
```

## Java tests

Run the Java tests across all modules.

```sh
./gradlew test
```

Run only the engine tests.

```sh
./gradlew :engine:test
```

Run only the backend tests.

```sh
./gradlew :backend:test
```

Run only the tests for research spikes.

```sh
./gradlew :spikes:test
```

## Frontend tests

Run the component tests with Vitest. Gradle refreshes the API types first.

```sh
./gradlew frontendTest
```

With npm, run the same component tests directly. Vitest runs once and exits.

```sh
npm test
```

To run E2E tests with Playwright, [start the application locally][3] and leave
it running. In a second terminal, run the tests with Gradle using an installed
copy of Chrome.

```sh
PLAYWRIGHT_CHANNEL=chrome ./gradlew frontendE2eTest
```

Use npm to run the same browser tests in Chrome.

```sh
PLAYWRIGHT_CHANNEL=chrome npm run test:e2e
```

Both commands use temporary refactorings and a browser test directory in
place of the native folder picker. Omit `PLAYWRIGHT_CHANNEL` to use Playwright's
Chromium if installed. Set `ROZA_BASE_URL` if the application uses another port.

## Checks

Run Java tests, Java formatting checks, Markdown linting, Vitest and the
frontend build. The full build runs these checks automatically. Run E2E tests
separately.

```sh
./gradlew check
```

Check Java formatting and run the engine tests.

```sh
./gradlew :engine:check
```

Check Java formatting and run the backend tests.

```sh
./gradlew :backend:check
```

Check Java formatting and run the spike tests.

```sh
./gradlew :spikes:check
```

Run the frontend component tests, check TypeScript types and build the UI.

```sh
./gradlew frontendTest frontendBuild
```

With npm, run the component tests and build the UI if the tests pass.

```sh
npm test && npm run build
```

## Continuous integration

On every push to any branch, [GitHub Actions][5] checks out the University
System submodule and runs `./gradlew build`. Playwright then starts the packaged
application, runs the E2E tests in Chrome and stops the application.

After a failure, GitHub Actions keeps any available diagnostics for seven days
in the `failure-diagnostics` artifact. These can include Gradle test reports,
the backend log and the Playwright report with screenshots and traces of failed
tests.

## Java formatting

Check Java formatting across all modules with Spotless. Each module runs
this check automatically as part of `check` and `build`.

```sh
./gradlew spotlessCheck
```

Run Spotless manually to fix Java formatting issues in place.

```sh
./gradlew spotlessApply
```

## Markdown linting

Check Markdown formatting across the project. The root `check` and `build`
tasks run this automatically.

```sh
./gradlew markdownLint
```

## Environment variables

Set these variables before starting the application to override the defaults.

| Environment variable                      | Default                |
| ----------------------------------------- | ---------------------- |
| `SERVER_ADDRESS`                          | `127.0.0.1`            |
| `SERVER_PORT`                             | `8080`                 |
| `ROZA_WORKSPACES`                         | `backend/refactorings` |
| `SPRING_SERVLET_MULTIPART_MAXFILESIZE`    | `1GB`                  |
| `SPRING_SERVLET_MULTIPART_MAXREQUESTSIZE` | `2GB`                  |
| `SERVER_TOMCAT_MAXHTTPFORMPOSTSIZE`       | `32MB`                 |
| `SERVER_TOMCAT_MAXPARTCOUNT`              | `50002`                |
| `SERVER_TOMCAT_MAXPARAMETERCOUNT`         | `50002`                |
| `SPRING_APPLICATION_NAME`                 | `roza-edge`            |
| `SPRINGDOC_APIDOCS_VERSION`               | `OPENAPI_3_0`          |

[1]: https://github.com/lucasPereira/roza
[2]: http://127.0.0.1:8080/
[3]: #run-the-application-locally
[4]: http://127.0.0.1:8080/v3/api-docs
[5]: .github/workflows/ci.yml
