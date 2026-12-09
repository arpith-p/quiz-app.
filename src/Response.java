import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** What the server sends back: a status, headers and a body. */
public final class Response {

    private final int status;
    private final String contentType;
    private final byte[] body;
    private final List<String[]> headers = new ArrayList<>();

    private Response(int status, String contentType, byte[] body) {
        this.status = status;
        this.contentType = contentType;
        this.body = body;
    }

    public static Response html(int status, String html) {
        return new Response(status, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
    }

    /** Sends the browser to another page with a GET request (also after a form was posted). */
    public static Response redirect(String location) {
        Response response = new Response(303, "text/plain; charset=utf-8", new byte[0]);
        response.header("Location", location);
        return response;
    }

    public Response header(String name, String value) {
        headers.add(new String[] {name, value});
        return this;
    }

    public int getStatus() {
        return status;
    }

    public String getContentType() {
        return contentType;
    }

    public byte[] getBody() {
        return body;
    }

    public List<String[]> getHeaders() {
        return headers;
    }
}
