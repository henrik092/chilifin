// Adapt the shared English-keyed catalog to Android resources at build time.
// Keep existing Wholphin translations (including plural rules) authoritative.
import groovy.json.JsonSlurper
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

abstract class WriteChiliFinLanguages : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val catalog: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resources: ConfigurableFileCollection
    @get:OutputDirectory abstract val directory: DirectoryProperty

    private val format = Regex("""%(?:(\d+)\$)?(?:0\d+|\.\d+)?[dsf]""")
    private val slot = Regex("""\{(\d+)}""")

    private fun translated(source: String, texts: Map<*, *>): String? {
        val fields = mutableMapOf<String, String>()
        val key = format.replace(source.replace("\\'", "'").replace("\\\"", "\"")) {
            val index = (it.groupValues[1].toIntOrNull() ?: 1) - 1
            fields["{$index}"] = it.value
            "{$index}"
        }
        val text = texts[key] as? String ?: return null
        require(slot.findAll(text).map { it.value }.sorted().toList() ==
            slot.findAll(key).map { it.value }.sorted().toList()) { "Invalid placeholders in $key: $text" }
        val value = slot.replace(text) { fields.getValue(it.value) }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("'", "\\'").replace("\"", "\\\"")
    }

    @TaskAction fun generate() {
        val out = directory.get().asFile
        out.deleteRecursively()
        val files = catalog.get().asFile
        val list = files.resolve("languages.json")
        list.copyTo(out.resolve("raw/chili_languages.json"))
        val parser = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder()
        fun entries(file: File): List<Element> {
            val children = parser.parse(file).documentElement.childNodes
            return (0 until children.length).mapNotNull { children.item(it) as? Element }
                .filter { it.tagName in setOf("string", "plurals") && it.getAttribute("translatable") != "false" }
        }
        val xml = resources.files.groupBy { it.parentFile.name }
        val sources = xml.getValue("values").flatMap(::entries).sortedBy { it.getAttribute("name") }
        val json = JsonSlurper()
        for (tag in json.parse(list, "UTF-8") as List<*>) {
            if (tag == "de" || tag == "en") continue
            val texts = json.parse(files.resolve("$tag.json"), "UTF-8") as Map<*, *>
            val qualifier = when (tag) {
                "he" -> "iw"
                "id" -> "in"
                else -> tag.toString().replace("-", "-r")
            }
            val folder = "values-$qualifier"
            val existing = xml[folder].orEmpty().flatMap(::entries).map { it.getAttribute("name") }.toSet()
            val output = out.resolve("$folder/chili_translations.xml")
            output.parentFile.mkdirs()
            output.bufferedWriter().use { writer ->
                writer.appendLine("<resources>")
                for (entry in sources) {
                    val name = entry.getAttribute("name")
                    if (name in existing) continue
                    if (entry.tagName == "string") {
                        val value = translated(entry.textContent, texts) ?: continue
                        writer.appendLine("""<string name="$name">$value</string>""")
                    } else {
                        val items = entry.getElementsByTagName("item")
                        val forms = (0 until items.length).mapNotNull { index ->
                            val item = items.item(index) as Element
                            val quantity = item.getAttribute("quantity")
                            val value = translated(item.textContent, texts) ?: return@mapNotNull null
                            """<item quantity="$quantity">$value</item>"""
                        }
                        if (forms.size == items.length) {
                            writer.appendLine("""<plurals name="$name">${forms.joinToString("")}</plurals>""")
                        }
                    }
                }
                writer.appendLine("</resources>")
            }
        }
    }
}

tasks.register<WriteChiliFinLanguages>("writeChiliFinLanguages") {
    catalog.set(rootProject.layout.projectDirectory.dir("i18n"))
    resources.from(fileTree("src/main/res") { include("values*/*.xml") })
    directory.set(layout.buildDirectory.dir("generated/chilifinLanguages"))
}
