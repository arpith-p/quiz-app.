package quizapp.web;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpServer;

import quizapp.service.QuizManager;

/** Small web server built on the HTTP server that is included in the JDK. */
public class WebServer {

    private final HttpServer server;
    private final ExecutorService workers = Executors.newFixedThreadPool(8);

    public WebServer(int port, QuizManager manager, Path webRoot) throws IOException {
        // Listens only on this computer.
        server = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext("/api/", new ApiHandler(manager));
        server.createContext("/", new StaticFileHandler(webRoot));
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
