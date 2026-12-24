# Repository Guidelines

## Project Structure

Krikbuzz Live serves one simulated cricket match from Spring Boot. In `src/main/java/live/`, `Game.java` owns REST endpoints, MongoDB persistence and scheduling. Keep scoring rules in `Cricket.java`, WebSocket replay in `Hub.java` and provider integration in `Brain.java`. Browser assets live under `src/main/resources/static/`.

## Build, Test, and Development Commands

Run commands from the repository root with Java 17+ and Maven 3.9. Follow `README.md` to start MongoDB on port 27018.

- `mvn spring-boot:run` starts development on port 8080 by default.
- `mvn test` runs JUnit tests without MongoDB.
- `mvn package` builds the executable JAR.
- Edit the Vue and Three.js components in `client/stadium.js`. Run `npm ci` and `npm run build` before packaging. Avoid hand edits to the generated static bundle.
- `docker compose up -d --build` runs the Redis cluster behind Nginx on port 8098. Use `python tests/cluster.py` to verify both WebSocket servers.
- `python tests/contract.py` exercises a running server on port 8097, including 50 simultaneous clients. Use a disposable database.

## Coding Style and Naming

Use four spaces for Java and two for JavaScript. Use PascalCase for classes and camelCase for methods. No formatter or linter is configured. Keep network calls to language models outside the simulator lock.

## Testing Guidelines

Name JUnit classes `*Test.java` under `src/test/java/live/`. Cover wide deliveries, over boundaries, replay ordering and prediction settlement when modifying those paths. No coverage threshold is configured.

## Commits and Pull Requests

Until a commit convention emerges, use short, imperative subjects such as `Add local setup instructions`. Keep each commit focused on one change.

In each pull request, explain the change and its motivation, link related issues, and list the checks you ran and their results. Flag any skipped checks and explain why. Include before-and-after screenshots for visible interface changes.
