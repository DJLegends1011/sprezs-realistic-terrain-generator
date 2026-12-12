// The About box (#about in index.html): the app's version, filled in when it opens, and the
// references, from the References section of docs/ARCHITECTURE.md (vite.config.js reads it).
import { getVersion } from '@tauri-apps/api/app';
import references from 'virtual:references';

/** A reference's text as nodes: markdown *italics* as <i>, `code` as <code>, the rest as text. */
function inline(text) {
  return text.split(/(\*[^*]+\*|`[^`]+`)/).filter(Boolean).map((part) => {
    if (part.startsWith('*') && part.endsWith('*') && part.length > 2) {
      const i = document.createElement('i');
      i.textContent = part.slice(1, -1);
      return i;
    }
    if (part.startsWith('`') && part.endsWith('`') && part.length > 2) {
      const c = document.createElement('code');
      c.textContent = part.slice(1, -1);
      return c;
    }
    return document.createTextNode(part);
  });
}

/** Fills in the box and wires its Close button. Returns the function that opens it. */
export function setUpAbout() {
  const box = document.getElementById('about');
  document.getElementById('about-refs-intro').replaceChildren(...inline(references.intro));
  document.getElementById('about-refs').replaceChildren(...references.items.map((item) => {
    const li = document.createElement('li');
    li.append(...inline(item));
    return li;
  }));
  document.getElementById('about-close').addEventListener('click', () => box.close());
  // A click on the backdrop (outside the box's own area) closes it too.
  box.addEventListener('click', (e) => {
    const r = box.getBoundingClientRect();
    if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) box.close();
  });
  return async () => {
    if (box.open) return;
    const version = document.getElementById('about-version');
    if (!version.textContent) version.textContent = await getVersion().then((v) => `Version ${v}`).catch(() => '');
    box.showModal();
    box.scrollTop = 0;
  };
}
