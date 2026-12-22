package com.example.linux

import java.io.File

data class LinuxPackage(
    val name: String,
    val version: String,
    val category: String,
    val summary: String,
    val sizeKb: Int,
    val sampleCommand: String,
    val scriptBody: String
)

class LinuxPackageManager(private val fs: LinuxFilesystem) {

    private val registryFile: File = File(fs.etcDir, "apt/installed.list")

    val catalog: List<LinuxPackage> = listOf(
        LinuxPackage(
            name = "tree",
            version = "2.1.1-ubuntu1",
            category = "Utilities",
            summary = "Display directory contents as an indented recursive tree",
            sizeKb = 48,
            sampleCommand = "tree ~",
            scriptBody = """
                #!/system/bin/sh
                TARGET="${'$'}{1:-.}"
                echo "${'$'}TARGET"
                find "${'$'}TARGET" -maxdepth 3 2>/dev/null | sed -e 's;[^/]*/;|____;g;s;____|; |;g'
            """.trimIndent()
        ),
        LinuxPackage(
            name = "cowsay",
            version = "3.03+dfsg2",
            category = "Fun",
            summary = "Configurable talking cow ASCII banner generator",
            sizeKb = 24,
            sampleCommand = "cowsay Hello Ubuntu on Android!",
            scriptBody = """
                #!/system/bin/sh
                MSG="${'$'}{*:-Moo from LinuxDesk!}"
                echo " ______________________________________"
                echo "< ${'$'}MSG >"
                echo " --------------------------------------"
                echo "        \\   ^__^"
                echo "         \\  (oo)\\_______"
                echo "            (__)\\       )\\/\\"
                echo "                ||----w |"
                echo "                ||     ||"
            """.trimIndent()
        ),
        LinuxPackage(
            name = "sysbench",
            version = "1.0.20",
            category = "System",
            summary = "Quick CPU & shell arithmetic benchmark utility",
            sizeKb = 96,
            sampleCommand = "sysbench",
            scriptBody = """
                #!/system/bin/sh
                echo "Running LinuxDesk CPU & I/O quick benchmark..."
                START=$(date +%s)
                i=0
                acc=0
                while [ ${'$'}i -lt 2500 ]; do
                  acc=$((acc + i))
                  i=$((i + 1))
                done
                END=$(date +%s)
                echo "Completed 2500 iterations (checksum=${'$'}acc) in $((END - START))s"
                echo "CPU Arch : $(uname -m)"
                echo "Cores    : $(grep -c ^processor /proc/cpuinfo 2>/dev/null || echo 1)"
            """.trimIndent()
        ),
        LinuxPackage(
            name = "htop",
            version = "3.3.0-1",
            category = "System",
            summary = "Snapshot of live Linux kernel memory, load average, and processes",
            sizeKb = 112,
            sampleCommand = "htop",
            scriptBody = """
                #!/system/bin/sh
                echo "=== LinuxDesk htop snapshot ==="
                echo "Kernel : $(uname -a)"
                echo "Load   : $(cat /proc/loadavg 2>/dev/null || echo N/A)"
                echo "Memory :"
                head -n 4 /proc/meminfo 2>/dev/null
                echo ""
                echo "Top Processes:"
                ps | head -n 15
            """.trimIndent()
        ),
        LinuxPackage(
            name = "figlet",
            version = "2.2.5-3",
            category = "Utilities",
            summary = "Render bold ASCII headline banners directly in terminal",
            sizeKb = 64,
            sampleCommand = "figlet LINUXDESK",
            scriptBody = """
                #!/system/bin/sh
                TEXT="${'$'}{*:-LINUXDESK}"
                LEN=${'$'}{#TEXT}
                echo "=========================================="
                echo "   >>>  ${'$'}TEXT  <<<"
                echo "=========================================="
            """.trimIndent()
        ),
        LinuxPackage(
            name = "todo",
            version = "1.4.0",
            category = "Productivity",
            summary = "Command-line task list stored in ~/Documents/todo.txt",
            sizeKb = 18,
            sampleCommand = "todo add Try LinuxDesk terminal",
            scriptBody = """
                #!/system/bin/sh
                FILE="${'$'}HOME/Documents/todo.txt"
                touch "${'$'}FILE"
                CMD="${'$'}1"
                shift
                case "${'$'}CMD" in
                  add)
                    echo "[ ] ${'$'}*" >> "${'$'}FILE"
                    echo "Added task: ${'$'}*"
                    ;;
                  clear)
                    : > "${'$'}FILE"
                    echo "Cleared todo list."
                    ;;
                  *)
                    echo "=== ~/Documents/todo.txt ==="
                    if [ ! -s "${'$'}FILE" ]; then
                      echo "(empty) Run: todo add <task>"
                    else
                      nl -w2 -s'. ' "${'$'}FILE"
                    fi
                    ;;
                esac
            """.trimIndent()
        ),
        LinuxPackage(
            name = "clock",
            version = "1.1.0",
            category = "Utilities",
            summary = "Display UTC, local time, epoch timestamp, and current month calendar",
            sizeKb = 16,
            sampleCommand = "clock",
            scriptBody = """
                #!/system/bin/sh
                echo "Local Time : $(date)"
                echo "UTC Time   : $(date -u)"
                echo "Unix Epoch : $(date +%s)"
            """.trimIndent()
        ),
        LinuxPackage(
            name = "netinfo",
            version = "1.2.1",
            category = "Network",
            summary = "Inspect network interfaces, routes, and DNS configuration",
            sizeKb = 38,
            sampleCommand = "netinfo",
            scriptBody = """
                #!/system/bin/sh
                echo "=== Network Interfaces ==="
                ip addr 2>/dev/null || ifconfig 2>/dev/null || echo "Interface inspection restricted by Android SELinux"
                echo ""
                echo "=== Hostname ==="
                cat "${'$'}ROOTFS/etc/hostname" 2>/dev/null || hostname
            """.trimIndent()
        )
    )

    init {
        // Pre-install tree and htop so first-time users immediately have rich tools
        if (!registryFile.exists()) {
            install("tree")
            install("htop")
        }
    }

    fun getInstalledNames(): Set<String> {
        if (!registryFile.exists()) return emptySet()
        return registryFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun isInstalled(packageName: String): Boolean = packageName in getInstalledNames()

    fun install(packageName: String): Result<LinuxPackage> {
        val pkg = catalog.firstOrNull { it.name.equals(packageName, ignoreCase = true) }
            ?: return Result.failure(IllegalArgumentException("Package '$packageName' not found in repository."))
        val binFile = File(fs.localBinDir, pkg.name)
        binFile.parentFile?.mkdirs()
        binFile.writeText(pkg.scriptBody + "\n")
        binFile.setExecutable(true)

        val current = getInstalledNames().toMutableSet()
        current.add(pkg.name)
        saveRegistry(current)
        return Result.success(pkg)
    }

    fun remove(packageName: String): Result<String> {
        val current = getInstalledNames().toMutableSet()
        if (!current.remove(packageName)) {
            return Result.failure(IllegalArgumentException("Package '$packageName' is not installed."))
        }
        File(fs.localBinDir, packageName).delete()
        saveRegistry(current)
        return Result.success(packageName)
    }

    fun resolveInstalledBinary(commandName: String): File? {
        val file = File(fs.localBinDir, commandName)
        return if (file.exists() && file.isFile) file else null
    }

    private fun saveRegistry(names: Set<String>) {
        registryFile.parentFile?.mkdirs()
        registryFile.writeText(names.sorted().joinToString("\n"))
    }
}
