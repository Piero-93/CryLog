/*
 * CryLog Hub — self-hosted baby monitor
 * Copyright (C) 2026 Piero Biagini
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 */

// Lo stile della pagina: l'unico blocco <style>, perché la CSP ne ammette uno solo.
// Il doppio backslash di \\203A è l'escape del template literal: nella CSS arriva
// \203A.
export const STYLE = `  /* Una scala sola per spaziature, raggi e pesi: è ciò che distingue una
     pagina disegnata da una assemblata. Tutto quello che segue usa questi.
     La tavolozza di base è scura, come nell'app; chi chiede il tema chiaro
     al sistema riceve quella chiara. */
  :root {
    color-scheme: dark light;
    --fg: #e3e2e6; --bg: #111318; --card: #1e2025; --muted: #9a9ca6;
    --accent: #aec6ff; --accent-text: #aec6ff; --on-accent: #002d6b; --border: #2a2c33; --line: #3a3c44;
    --danger: #f0958c;
    --good-bg: #1f4a2c; --good-fg: #9fe0b0; --good-line: #2c6a40; --good-ink: #cdeed6;
    --bar: #7fd38f; --sel: #2e4a7d; --sel-fg: #e3e2e6;
    --s1: 8px; --s2: 12px; --s3: 16px; --s4: 24px; --s5: 32px;
    --r-card: 14px; --r-ctl: 10px;
    --shadow: none;
  }
  @media (prefers-color-scheme: light) {
    :root {
      --fg: #101418; --bg: #f4f6f8; --card: #fff; --muted: #5b6472;
      --accent: #2f6fed; --accent-text: #2a63d4; --on-accent: #fff; --border: #e2e6ea; --line: #d3d9df;
      --danger: #c0362c;
      --good-bg: #e8f5ec; --good-fg: #0f6b34; --good-line: #bfe3cc; --good-ink: #0f6b34;
      --bar: #2f6fed; --sel: #2f6fed; --sel-fg: #fff;
      --shadow: 0 1px 2px rgba(16, 20, 24, .05), 0 1px 8px rgba(16, 20, 24, .04);
    }
  }
  * { box-sizing: border-box; }
  body { margin: 0; background: var(--bg); color: var(--fg);
         font: 15px/1.55 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
         -webkit-font-smoothing: antialiased; }
  main { max-width: 64rem; margin: 0 auto; padding: var(--s4) var(--s3) var(--s5); }
  [hidden] { display: none !important; }

  /* Barra in alto: marchio, schede, stato dell'Hub. Le schede sono le stesse
     dell'app; su una pagina da PC stanno in alto invece che in basso. Sul
     telefono vanno a capo su una riga loro, a tutta larghezza. */
  .topbar { border-bottom: 1px solid var(--border); }
  .topbar .in { max-width: 64rem; margin: 0 auto; padding: 0 var(--s3); display: flex;
                flex-wrap: wrap; align-items: center; column-gap: var(--s2); }
  .topbar img { width: 30px; height: 30px; border-radius: 8px; flex: none; margin: var(--s2) 0; }
  .brand { font-size: 1.1rem; letter-spacing: -.01em; margin-right: var(--s3); }
  .tabs { display: flex; gap: 2px; order: 3; width: 100%; }
  .tabs a { flex: 1; text-align: center; padding: 10px var(--s2); color: var(--muted);
            text-decoration: none; font-weight: 500; font-size: .92rem;
            border-bottom: 2px solid transparent; margin-bottom: -1px; }
  .tabs a:hover { color: var(--fg); }
  .tabs a[aria-current] { color: var(--accent-text); border-bottom-color: var(--accent); }
  .tabs a:focus-visible { outline: 2px solid var(--accent); outline-offset: -2px; }
  .topbar .pill { margin-left: auto; }
  @media (min-width: 40rem) {
    .tabs { order: 0; width: auto; }
    .tabs a { flex: none; padding: 16px var(--s3); }
  }

  .pill { font-size: .78rem; font-weight: 600; padding: 5px 11px; border-radius: 999px;
          border: 1px solid var(--border); color: var(--muted); white-space: nowrap; }
  .pill:empty { display: none; }
  .pill.on { background: var(--good-bg); color: var(--good-fg); border-color: var(--good-line); }
  .pill.off { color: var(--danger); border-color: color-mix(in srgb, var(--danger) 35%, transparent); }

  /* Due colonne solo dove c'è spazio: sul telefono è una colonna sola, nello
     stesso ordine in cui si legge. */
  .grid { display: grid; gap: 0 var(--s5); grid-template-columns: 1fr; align-items: start; }
  @media (min-width: 60rem) { .grid.two { grid-template-columns: 1.4fr 1fr; } }
  .grid > div { min-width: 0; }
  .narrow { max-width: 40rem; margin: 0 auto; }

  h1 { font-size: 1.3rem; font-weight: 500; letter-spacing: -.01em; margin: 0; }
  h2 { font-size: .8rem; font-weight: 700; letter-spacing: .07em; text-transform: uppercase;
       color: var(--muted); margin: var(--s4) 0 var(--s2); }
  .narrow > h2:first-child { margin-top: 0; }
  @media (min-width: 60rem) { h2.gap { margin-top: 0; } }

  .card { background: var(--card); border: 1px solid var(--border); border-radius: var(--r-card);
          padding: var(--s3); margin-bottom: var(--s2); box-shadow: var(--shadow); }

  .room { margin-bottom: var(--s3); }
  .room small { display: flex; align-items: center; gap: 6px; color: var(--muted); font-size: .82rem; }

  /* L'eroe, come nell'app: la scheda cambia tono quando l'audio scorre
     davvero, così lo stato si legge da lontano senza leggere parole. */
  .hero { transition: background-color .25s, border-color .25s, color .25s; }
  .hero.live { background: var(--good-bg); border-color: var(--good-line); color: var(--good-ink); }
  .hero.live .sub, .hero.live .axis { color: var(--good-fg); }
  .state.headline { display: block; color: var(--fg); font-size: 1.15rem; font-weight: 500; }
  .state.headline.live { color: var(--good-ink); }
  .state.headline.bad { color: var(--danger); }
  /* Senza uno stato da dire, la scheda dice che è pronta: un testo che c'è
     solo nello stile, così il confronto con gli stati veri resta sul testo. */
  .headline:empty::before { content: "Pronto"; }
  .sub { display: block; color: var(--muted); font-size: .85rem; min-height: 1.3em; margin-bottom: var(--s2); }

  label { display: block; font-size: .82rem; font-weight: 500; color: var(--muted); margin-bottom: 6px; }
  input, select, button { font-family: inherit; }
  input, select { width: 100%; padding: 11px var(--s2); font-size: .95rem; border-radius: var(--r-ctl);
                  border: 1px solid var(--line); background: var(--bg); color: var(--fg); }
  input:focus-visible, select:focus-visible, button:focus-visible, summary:focus-visible
    { outline: 2px solid var(--accent); outline-offset: 2px; }
  button { width: 100%; padding: 12px; font-size: .95rem; font-weight: 600; margin-top: var(--s2);
           border: 0; border-radius: 999px; background: var(--accent); color: var(--on-accent);
           cursor: pointer; transition: filter .15s; }
  button:hover:not(:disabled) { filter: brightness(1.07); }
  button:disabled { opacity: .45; cursor: default; }
  .ghost { background: transparent; color: var(--fg); border: 1px solid var(--line); }
  .first { margin-top: 0; }
  .big { font-size: 1.05rem; padding: 15px; }
  select { margin-top: var(--s1); }

  .chart { width: 100%; height: 116px; display: block; border-radius: var(--r-ctl);
           background: color-mix(in srgb, var(--fg) 5%, transparent); }
  .axis { display: flex; justify-content: space-between; color: var(--muted);
          font-size: .75rem; margin: 6px 2px 0; }
  .state { font-size: .82rem; color: var(--muted); font-weight: 500; }
  .state.live { color: var(--good-fg); }
  .state.bad { color: var(--danger); }
  .named { margin-top: var(--s2); }
  .hint { color: var(--muted); font-size: .78rem; margin: 6px 2px var(--s2); }
  .setting { margin-bottom: var(--s3); }
  .setting:last-child { margin-bottom: 0; }
  .setting label { display: flex; justify-content: space-between; }
  input[type=range] { padding: 0; border: 0; background: transparent; accent-color: var(--accent); }
  .segmented { display: flex; gap: var(--s1); }
  .segmented button { margin-top: 0; background: transparent; color: var(--fg); border-radius: var(--r-ctl);
                      border: 1px solid var(--line); font-weight: 500; }
  .segmented button.on { background: var(--sel); color: var(--sel-fg); border-color: var(--sel); }

  /* Il rilevamento sta richiuso: serve di rado, e la riga che resta in vista
     dice già come è regolato. */
  .fold { padding: 0; }
  .fold > summary { list-style: none; cursor: pointer; padding: var(--s3); display: flex;
                    align-items: center; gap: var(--s2); }
  .fold > summary::-webkit-details-marker { display: none; }
  .fold > summary::before { content: "\\203A"; color: var(--muted); font-size: 1.2rem; line-height: 1;
                            transition: transform .15s; flex: none; }
  .fold[open] > summary::before { transform: rotate(90deg); }
  .fold .what { flex: 1; min-width: 0; }
  .fold .what strong { display: block; font-weight: 500; }
  .fold .what span { display: block; color: var(--muted); font-size: .78rem; }
  .fold .body { padding: 0 var(--s3) var(--s3); }

  .switchrow { display: flex; align-items: center; gap: var(--s2); }
  .switchrow .who { flex: 1; }
  .switch { border: 1px solid var(--muted); width: 44px; height: 24px; padding: 0; margin: 0; border-radius: 12px; flex: none;
            background: var(--line); position: relative; transition: background-color .15s; }
  .switch::after { content: ""; position: absolute; top: 4px; left: 4px; width: 16px; height: 16px;
                   border-radius: 50%; background: var(--muted); transition: left .15s, background-color .15s; }
  .switch[aria-checked=true] { background: var(--accent); }
  .switch[aria-checked=true]::after { left: 24px; background: var(--on-accent); }

  .keyrow { display: flex; align-items: center; gap: var(--s2); }
  .keyrow .who { flex: 1; }

  .code { font: 700 2.2rem/1.2 ui-monospace, "SF Mono", Menlo, Consolas, monospace;
          letter-spacing: .14em; text-align: center; margin: var(--s3) 0 4px; color: var(--accent); }
  .expiry { text-align: center; color: var(--muted); font-size: .85rem; }
  .expiry.soon { color: var(--danger); }
  .error { color: var(--danger); font-size: .85rem; margin-top: var(--s2); }
  .steps { color: var(--muted); font-size: .85rem; margin-top: var(--s3); }
  .steps ol { padding-left: 1.1rem; margin: 4px 0 0; }
  .steps li { display: list-item; padding: 2px 0; border: 0; }

  ul { list-style: none; margin: 0; padding: 0; }
  ul > li { display: flex; align-items: center; gap: var(--s2); padding: 10px 0;
            border-bottom: 1px solid var(--border); }
  ul > li:last-child { border-bottom: 0; }
  ul > li:first-child { padding-top: 0; }
  ul > li:last-child { padding-bottom: 0; }
  li.empty { color: var(--muted); justify-content: center; padding: var(--s3) 0; font-size: .9rem; }
  .dot { width: 8px; height: 8px; border-radius: 50%; background: var(--line); flex: none; }
  .dot.on { background: var(--good-fg); }
  .who { min-width: 0; }
  .who strong { display: block; font-weight: 500; overflow: hidden;
                text-overflow: ellipsis; white-space: nowrap; }
  .who span { color: var(--muted); font-size: .8rem; }
  ul .who { flex: 1; }
  .remove { width: auto; margin: 0; padding: 6px 12px; font-size: .8rem; font-weight: 500;
            background: transparent; color: var(--muted); border: 1px solid var(--line); }
  .devices .remove { color: var(--danger); }
  .events .what { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .events .peak, .events .when { color: var(--muted); font-size: .8rem;
                                 font-variant-numeric: tabular-nums; flex: none; }
  .events li.fresh .what { font-weight: 600; }
  audio { display: none; }`

