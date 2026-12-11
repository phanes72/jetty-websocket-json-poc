# Jetty WebSocket JSON POC

A standalone Java 17 experiment comparing an embedded Jetty WebSocket server with a hand-written protocol implementation. The server receives UTF-8 JSON text, saves it to a file and echoes it. The client uses the standard Java 17 WebSocket API.

## Layout

- `websocket-server`: independent Maven JAR using Jetty 12 Core.
- `websocket-client`: independent Maven JAR with no third-party dependencies.
- Root `pom.xml`: optional build aggregator, not a parent POM.

The Maven group and artifact IDs are distinct from the native WebSocket POC. No Spring, Jakarta EE APIs or JSON parsing library are required. Jetty dependencies and their transitive libraries must be available in your approved Maven repositories. The version selected for this example is 12.0.41; do not assume older major versions are source-compatible.

## Build

From the repository root:

```sh
java -version
mvn -version
mvn clean install
```

Build separately if desired:

```sh
mvn -f websocket-server/pom.xml clean install
mvn -f websocket-client/pom.xml clean install
```

The server POM declares `org.eclipse.jetty:jetty-server` and `org.eclipse.jetty.websocket:jetty-websocket-jetty-server` at the same version. Maven resolves their transitive dependencies. Check the resolved tree using `mvn -f websocket-server/pom.xml dependency:tree` if the plugin is available. No repositories or credentials are configured. Offline builds require all artifacts and build plugins to be cached. Maven plugin versions are not pinned to accommodate environments with limited plugin availability.

## Run in Eclipse

Import through **File > Import > Maven > Existing Maven Projects**. Select the repository root and all three POMs. If you have the native POC in the same workspace, keep the project names distinct (the new artifact IDs include `jetty-poc-`). Set both Java modules to JavaSE-17.

Create two **Java Application** configurations through **Run > Run Configurations**:

| Setting | Server | Client |
|---|---|---|
| Name | Jetty WebSocket Server | Jetty POC Client |
| Project | jetty-poc-websocket-server | jetty-poc-websocket-client |
| Main class | `com.example.websocket.server.WebSocketServer` | `com.example.websocket.client.WebSocketClient` |
| Program arguments | `18766 received.json` | `ws://127.0.0.1:18766/ message.json` |
| JRE | JavaSE-17 | JavaSE-17 |
| Working directory | Server module directory | Client module directory |

Use the actual Eclipse project names if they differ. In the Arguments tab use the default working directory (the corresponding module). Keep the default runtime classpath including Maven Dependencies. Under Common save as a local file. Start the server first, then the client. The client should verify the echo and close with code 1000. Stop the server with Terminate. Refresh the server project to see `received.json`.

## Run in two terminals

Unlike the native server, the Jetty server needs its dependency JARs on the runtime classpath. From the repository root, build as described above. In terminal 1:

```sh
cd websocket-server
mvn dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
java -cp "target/classes:$(cat target/classpath.txt)" com.example.websocket.server.WebSocketServer
```

The classpath goal requires an available Maven dependency plugin. Eclipse can launch with Maven Dependencies instead. A missing SLF4J logging provider may cause a warning; the demo uses standard console output.

In terminal 2, from the repository root:

```sh
cd websocket-client
java -cp target/classes com.example.websocket.client.WebSocketClient
```

From the repository root, compare files after a Java client test:

```sh
diff -u websocket-client/message.json websocket-server/received.json
```

The default endpoint is `ws://127.0.0.1:18766/`. The original POC can use its own port independently. To change ports or file paths, pass `[port] [output-file]` to the server or `[ws-uri] [input-file]` to the client. Stop the server with Ctrl+C.

## Test with Firefox

Start the server. Open `about:blank`, press F12 and select Console. Type the following commands yourself if paste protection is enabled:

```javascript
var socket = new WebSocket("ws://127.0.0.1:18766/");
socket.onmessage = e => console.log(e.data);
socket.readyState
```

Wait for state `1` (OPEN), then send:

```javascript
socket.send('{"message":"Hello from Firefox!"}');
```

Expect the same text in the browser console and in `received.json`. Close the connection:

```javascript
socket.close(1000);
```

## Test with curl

If `curl --version` lists `ws` and `wss`, try:

```sh
curl -v -N --max-time 5 ws://127.0.0.1:18766/
```

Expect HTTP 101 Switching Protocols. A timeout after a successful handshake is acceptable for this handshake-only test. This command does not verify JSON transmission.

## Integration example

```java
import com.example.websocket.server.WebSocketServer;

WebSocketServer server = new WebSocketServer(18766, json -> {
    System.out.println("Received JSON: " + json);
});
server.start();
// Keep the reference and call server.stop() when the host shuts down.
```

Both lifecycle methods may throw checked exceptions. Jetty manages its own threads and can handle multiple sessions. The callback runs on Jetty-managed threads and must be thread-safe; avoid lengthy blocking work and hand off UI operations to the appropriate thread. The standalone demo serializes writes to its single output file, which is overwritten by the most recent write. The host must include compatible Jetty dependencies at runtime and check for classpath/version conflicts. An independent POM does not guarantee runtime isolation.

## What Jetty handles

The TCP listener, HTTP upgrade, frame encoding, masking, fragmentation, ping/pong, close processing and networking threads are provided by Jetty. Our application configures the endpoint, receives complete text messages, saves the file and echoes messages. The `Session.Listener` callbacks and explicit `demand()` control when additional events are delivered after an asynchronous echo.

## Scope and limitations

- Loopback only; root endpoint `/`; UTF-8 text with a 1 MiB limit; binary messages are rejected.
- JSON is not parsed or validated. No filename is transmitted.
- No TLS, authentication, authorization or browser origin validation. Use only synthetic data and stop the server after the test. Loopback is not an authentication boundary.
- This is a local experiment, not a production configuration. Review dependency versions, security requirements, lifecycle and resource limits before any deployment.
- Jetty 12 is a chosen reference version, not a claim that it is present in any particular environment. Jetty 9, 10 and 11 have different WebSocket APIs and artifacts; do not simply change the version number to an older major release.

## Verification status

The client was compiled using `javac --release 17` on OpenJDK 21. Server API usage was checked against the Jetty 12 documentation, but Maven and the Jetty dependencies were not available in the creation environment, so the full build and round-trip tests have not yet been executed for this project. Run the tests above locally before claiming verification.

## References

- [Jetty 12 WebSocket server programming guide](https://jetty.org/docs/jetty/12/programming-guide/server/websocket.html)
- [Jetty 12 WebSocket events and demand](https://jetty.org/docs/jetty/12/programming-guide/client/websocket.html)

Keep this repository generic and use only independently written examples and synthetic data. Generated files and Eclipse metadata are excluded from Git.
