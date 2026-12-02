import { spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const frontend = fileURLToPath(new URL('../', import.meta.url))
const compiler = fileURLToPath(new URL('../node_modules/@dcloudio/vite-plugin-uni/bin/uni.js', import.meta.url))
const output = fileURLToPath(new URL('../unpackage/dist/build/h5/', import.meta.url))

const result = spawnSync(process.execPath, [compiler, 'build', '-p', 'h5'], {
  cwd: frontend,
  env: { ...process.env, UNI_INPUT_DIR: frontend, UNI_OUTPUT_DIR: output },
  stdio: 'inherit'
})
if (result.error) throw result.error
process.exitCode = result.status ?? 1
