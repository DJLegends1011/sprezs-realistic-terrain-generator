import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vite';

// The References section at the end of docs/ARCHITECTURE.md, the one list of the papers the
// generator's methods come from. The About box shows it, read from there when the page is built.
const ARCHITECTURE = fileURLToPath(new URL('../docs/ARCHITECTURE.md', import.meta.url));
const REFERENCES = 'virtual:references';

/** The section as { intro, items }: its first paragraph, and each bullet as one line of text, still
 * with its markdown *italics* and `code` (about.js draws them). Throws if the section is gone, so
 * the About box can't lose its references without the build saying so. */
function readReferences() {
  const text = readFileSync(ARCHITECTURE, 'utf8').replace(/\r\n/g, '\n');
  const start = text.indexOf('\n## References\n');
  if (start < 0) throw new Error(`${ARCHITECTURE} has no "## References" section for the About box`);
  const rest = text.slice(start + '\n## References\n'.length);
  const end = rest.search(/^#{1,2} /m);
  const lines = (end < 0 ? rest : rest.slice(0, end)).split('\n');
  const intro = [], items = [];
  for (const line of lines) {
    if (line.startsWith('* ')) items.push(line.slice(2).trim());
    else if (/^\s+\S/.test(line) && items.length) items[items.length - 1] += ` ${line.trim()}`;
    else if (line.trim() && !items.length) intro.push(line.trim());
  }
  if (!items.length) throw new Error(`the References section of ${ARCHITECTURE} lists nothing`);
  return { intro: intro.join(' '), items };
}

function references() {
  return {
    name: 'references',
    resolveId(id) { return id === REFERENCES ? `\0${REFERENCES}` : null; },
    load(id) {
      if (id !== `\0${REFERENCES}`) return null;
      this.addWatchFile(ARCHITECTURE);
      return `export default ${JSON.stringify(readReferences())};`;
    },
  };
}

// Tauri expects a fixed port and handles the window itself.
export default defineConfig({
  clearScreen: false,
  plugins: [references()],
  server: { port: 1420, strictPort: true, watch: { ignored: ['**/src-tauri/**'] } },
  build: { target: 'chrome110', outDir: 'dist', emptyOutDir: true },
});
