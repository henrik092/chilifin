import { spawnSync } from 'node:child_process'

// Use the repository wrapper. This independent Kotlin/JS build does not need the Android SDK.
const windows = process.platform === 'win32'
const command = windows ? 'cmd.exe' : './tools/gradle-gedrosselt.sh'
const args = windows ? ['/d', '/c', 'gradlew.bat', '--no-daemon'] : []
const result = spawnSync(command, [...args, '-p', 'player-core', 'webModule'], {
  cwd: new URL('../../', import.meta.url),
  stdio: 'inherit',
})
if (result.error) throw result.error
process.exitCode = result.status ?? 1
