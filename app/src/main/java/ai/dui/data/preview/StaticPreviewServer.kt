package ai.dui.data.preview

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * A tiny static web server for the Preview tab: it serves one project folder on 127.0.0.1 so a plain
 * HTML/CSS/JS build (a calculator, a landing page, a dist/ folder) can be opened in the WebView without
 * any dev server, npm, or Linux tools.
 *
 * Only files inside the served folder are readable (paths are canonicalised and checked), it binds to
 * loopback only, and it is meant to be short lived: the Preview screen stops it when it goes away.
 */
object StaticPreviewServer {
    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null

    @Volatile
    var port: Int = 0
        private set

    @Volatile
    var rootDir: File? = null
        private set

    /** Serves [dir] on a free loopback port and returns it, or null when the folder is not usable. */
    @Synchronized
    fun start(dir: File): Int? {
        val root = runCatching { dir.canonicalFile }.getOrNull() ?: return null
        if (!root.isDirectory) return null
        if (rootDir == root && port != 0 && server?.isClosed == false) return port
        stop()
        return runCatching {
            val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
            server = socket
            rootDir = root
            port = socket.localPort
            acceptThread = Thread({ acceptLoop(socket, root) }, "preview-static-server").apply {
                isDaemon = true
                start()
            }
            port
        }.getOrElse {
            runCatching { server?.close() }
            server = null
            rootDir = null
            port = 0
            null
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        acceptThread?.interrupt()
        acceptThread = null
        rootDir = null
        port = 0
    }

    private fun acceptLoop(socket: ServerSocket, root: File) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: continue
            Thread({ handle(client, root) }, "preview-static-client").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handle(client: Socket, root: File) {
        client.use { socket ->
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            val requestLine = readLine(input) ?: return
            // Drain the headers (we only need the request line).
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
            }
            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0) ?: ""
            if (method != "GET" && method != "HEAD") {
                writeResponse(output, 405, "text/plain", "Method not allowed".toByteArray(), method == "HEAD")
                return
            }
            val rawPath = parts.getOrNull(1) ?: "/"
            val path = URLDecoder.decode(rawPath.substringBefore('?').substringBefore('#'), "UTF-8")
            val file = resolve(root, path)
            if (file == null || !file.isFile) {
                val index = defaultPage(root)
                // Deep links from the page ("/calc") fall back to the default page, like a static SPA host.
                if (index != null && path.substringAfterLast('/').contains('.') == false) {
                    writeResponse(output, 200, mimeType(index.name), index.readBytes(), method == "HEAD")
                } else {
                    writeResponse(output, 404, "text/plain", "Not found".toByteArray(), method == "HEAD")
                }
                return
            }
            if (!file.path.startsWith(root.path + File.separator) && file.path != root.path) {
                writeResponse(output, 403, "text/plain", "Forbidden".toByteArray(), method == "HEAD")
                return
            }
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes == null) {
                writeResponse(output, 500, "text/plain", "Could not read the file".toByteArray(), method == "HEAD")
            } else {
                writeResponse(output, 200, mimeType(file.name), bytes, method == "HEAD")
            }
        }
    }

    private fun resolve(root: File, path: String): File? {
        val clean = path.trimStart('/').takeIf { it.isNotEmpty() } ?: "index.html"
        val candidate = File(root, clean).let {
            if (clean.endsWith("/")) File(it, "index.html") else it
        }
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        return if (canonical.path == root.path || canonical.path.startsWith(root.path + File.separator)) {
            canonical.takeIf { it.isFile } ?: canonical.takeIf { it.isDirectory }?.let { File(it, "index.html") }
        } else {
            null
        }
    }

    /** index.html, or the folder's only/first .html file (a page named calculator.html still opens). */
    private fun defaultPage(root: File): File? {
        File(root, "index.html").takeIf { it.isFile }?.let { return it }
        return root.listFiles()
            ?.filter { it.isFile && it.extension.equals("html", true) }
            ?.minByOrNull { it.name }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val builder = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (builder.isEmpty()) null else builder.toString()
            if (b == '\n'.code) return builder.toString().trimEnd('\r')
            builder.append(b.toChar())
            if (builder.length > 8192) return builder.toString()
        }
    }

    private fun writeResponse(
        output: BufferedOutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        headOnly: Boolean
    ) {
        val reason = when (status) {
            200 -> "OK"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            else -> "Error"
        }
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(header.toByteArray())
        if (!headOnly) output.write(body)
        output.flush()
    }

    private fun mimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "js", "mjs" -> "text/javascript; charset=utf-8"
        "json", "map" -> "application/json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "ico" -> "image/x-icon"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "wasm" -> "application/wasm"
        "txt" -> "text/plain; charset=utf-8"
        "xml" -> "application/xml"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "pdf" -> "application/pdf"
        else -> "application/octet-stream"
    }
}
