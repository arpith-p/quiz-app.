package quizapp;

import java.io.IOException;
import java.io.Reader;
import java.net.BindException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import quizapp.service.QuestionBank;
import quizapp.service.QuizManager;
import quizapp.web.WebServer;

/** Entry point: reads the settings, loads the questions and starts the server. */
public class QuizApplication {

    public static void main(String[] args) {
        try {
            Properties settings = loadSettings(Path.of("config.properties"), args);
            int port = readNumber(settings, "port", 8080);
            int secondsPerQuestion = readNumber(settings, "secondsPerQuestion", 30);
            int passPercentage = readNumber(settings, "passPercentage", 40);

            QuestionBank bank = QuestionBank.load(Path.of("data", "questions.txt"));
            QuizManager manager = new QuizManager(bank, secondsPerQuestion, passPercentage);
            WebServer server = new WebServer(port, manager, Path.of("web"));
            server.start();

            System.out.println("Loaded " + bank.size() + " questions.");
            System.out.println("Quiz App is running at http://localhost:" + server.getPort());
            System.out.println("Press Ctrl+C to stop.");
        } catch (BindException e) {
            System.err.println("The port is already in use. Try: --port=8081");
            System.exit(1);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("Could not start the application: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Values given as --name=value override those in the properties file. */
    static Properties loadSettings(Path file, String[] args) throws IOException {
        Properties settings = new Properties();
        if (Files.exists(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                settings.load(reader);
            }
        }
        for (String arg : args) {
            int equals = arg.indexOf('=');
            if (!arg.startsWith("--") || equals < 3) {
                throw new IllegalArgumentException("Unknown argument: " + arg);
            }
            settings.setProperty(arg.substring(2, equals), arg.substring(equals + 1));
        }
        return settings;
    }

    private static int readNumber(Properties settings, String name, int fallback) {
        String value = settings.getProperty(name);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Setting " + name + " must be a whole number");
        }
    }
}
