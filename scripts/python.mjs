import { spawn } from "node:child_process";
import { existsSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const win = process.platform === "win32";
const venv = win
  ? path.join(root, ".venv", "Scripts", "python.exe")
  : path.join(root, ".venv", "bin", "python");

const command = existsSync(venv) ? venv : win ? "py" : "python3";
const prefix = command === "py" ? ["-3.13"] : [];
const child = spawn(command, [...prefix, ...process.argv.slice(2)], {
  stdio: "inherit",
  cwd: root,
  shell: false,
});
child.on("exit", (code) => process.exit(code ?? 1));
