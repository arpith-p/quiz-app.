import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpServer;

/** Small web server built on the HTTP server that is included in the JDK. */
public class WebServer {

    private final HttpServer server;
    private final ExecutorService workers = Executors.newFixedThreadPool(8);

    public WebServer(int port, QuizManager manager, UserStore users, AttemptStore attempts,
                     Path webRoot, boolean allowRegistration) throws IOException {
        // Listens only on this computer.
        server = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        int actualPort = server.getAddress().getPort();
        server.createContext("/style.css", new StaticFileHandler(webRoot));
        server.createContext("/", new AppHandler(manager, users, attempts, new SessionManager(),
                actualPort, allowRegistration));
        server.setExecutor(workers);
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
        workers.shutdown();
    }

    public int getPort() {
        return server.getAddress().getPort();
    }
}
