package perfettolab

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.io.ByteArrayOutputStream
import kotlin.system.exitProcess

object DiagnosticCli {
    private fun read(path: Path): ByteArray = Files.newInputStream(path).use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= 5_000_000) { "Input exceeds 5 MB. No report generated." }
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }
    fun writeExclusive(path: Path, report: DiagnosticReport) { Files.write(path,report.canonicalBytes(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE) }
    fun run(args: Array<String>): Int {
        return try {
            val options=linkedMapOf<String,String>(); var i=0
            while(i<args.size) { val key=args[i++]; require(key in setOf("--extraction","--windows","--association","--output") && i<args.size && key !in options) { "Invalid command-line arguments" }; options[key]=args[i++] }
            val extraction=read(Paths.get(requireNotNull(options["--extraction"]) { "--extraction required" }))
            val windows=options["--windows"]?.let { read(Paths.get(it)) }
            val output=Paths.get(requireNotNull(options["--output"]) { "--output required" })
            val report=DiagnosticPipeline.analyze(extraction,windows,options["--association"] ?: "unverified")
            writeExclusive(output,report)
            println("{\"status\":\"${report.status}\"}")
            if(report.hasFailure()) 1 else 0
        } catch(e: Exception) { System.err.println(e.message ?: "Diagnostic command failed"); 1 }
    }
    @JvmStatic fun main(args: Array<String>) { exitProcess(run(args)) }
}
