const API_URL = "https://ota.f1ndle.biz/api/app.json";
const HISTORY_URL = "https://ota.f1ndle.biz/api/history.json";
const LATEST_BASE = "https://ota.f1ndle.biz/latest";
const FALLBACK_VERSION = "3.9.3";

const ABI_NAMES = {
  "arm64-v8a": "ARM64",
  "armeabi-v7a": "ARMv7",
  x86_64: "x86_64",
  universal: "Universal",
};

function formatBytes(bytes) {
  if (!Number.isFinite(bytes) || bytes <= 0) return "APK";
  const units = ["Б", "КБ", "МБ", "ГБ"];
  let value = bytes;
  let index = 0;
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024;
    index += 1;
  }
  const digits = index === 0 ? 0 : 1;
  return `${value.toFixed(digits)} ${units[index]}`;
}

function formatDate(value) {
  if (!value) return "";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "";
  return date.toLocaleDateString("ru-RU", {
    day: "numeric",
    month: "long",
    year: "numeric",
  });
}

function escapeHtml(value) {
  return String(value)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function setVersion(version) {
  if (!version) return;
  document.querySelectorAll("[data-version]").forEach((node) => {
    node.textContent = `v${version}`;
  });
}

function applyManifest(data) {
  if (!data || !data.version || !data.artifacts) return false;
  setVersion(data.version);

  const arm64 = data.artifacts["arm64-v8a"];
  const hero = document.getElementById("hero-download");
  const heroSize = document.querySelector("[data-hero-size]");
  if (arm64 && hero) {
    hero.href = arm64.url;
    if (heroSize) heroSize.textContent = formatBytes(arm64.size);
  }

  document.querySelectorAll(".download-card[data-abi]").forEach((card) => {
    const abi = card.dataset.abi;
    const artifact = data.artifacts[abi];
    if (!artifact) {
      card.hidden = true;
      return;
    }
    const link = card.querySelector(".download-link");
    const size = card.querySelector("[data-size]");
    const sha = card.querySelector("[data-sha]");
    const copy = card.querySelector("[data-copy]");
    if (link) link.href = artifact.url || `${LATEST_BASE}/${abi}.apk`;
    if (size) size.textContent = formatBytes(artifact.size);
    if (sha) sha.textContent = artifact.sha256 || "—";
    if (copy) copy.dataset.sha = artifact.sha256 || "";
    card.dataset.version = data.version;
  });

  const versionBadge = document.querySelector(".version-badge [data-version]");
  if (versionBadge && data.version) versionBadge.textContent = `v${data.version}`;

  return true;
}

async function loadManifest() {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 8000);
  try {
    const response = await fetch(`${API_URL}?t=${Date.now()}`, {
      cache: "no-store",
      signal: controller.signal,
    });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const data = await response.json();
    if (!applyManifest(data)) throw new Error("Некорректный манифест");
  } catch (error) {
    console.warn("Не удалось загрузить манифест обновлений:", error);
    setVersion(FALLBACK_VERSION);
    const note = document.querySelector(".download-note");
    if (note) {
      note.innerHTML =
        "Не удалось получить данные о версии. Ссылки ведут на последнюю сборку — " +
        'если файл не скачивается, откройте <a href="https://ota.f1ndle.biz/api/app.json">манифест</a>.';
    }
  } finally {
    clearTimeout(timer);
  }
}

function renderHistory(data) {
  const container = document.getElementById("releases");
  if (!container) return;
  const releases = Array.isArray(data.releases) ? data.releases : [];
  if (releases.length === 0) {
    container.innerHTML =
      '<article class="release"><div class="release-body"><p>Пока нет опубликованных версий.</p></div></article>';
    return;
  }

  container.innerHTML = releases
    .slice(0, 3)
    .map((release) => {
      const notes = release.notesHtml
        ? release.notesHtml
        : `<p>${escapeHtml(release.notes || "")}</p>`;
      return `
        <article class="release">
          <div class="release-head">
            <h3>v${escapeHtml(release.version || "?")}</h3>
            <span class="release-date">${escapeHtml(formatDate(release.publishedAt))}</span>
          </div>
          <div class="release-body">${notes}</div>
        </article>`;
    })
    .join("");
}

async function loadHistory() {
  const container = document.getElementById("releases");
  try {
    const response = await fetch(`${HISTORY_URL}?t=${Date.now()}`, {
      cache: "no-store",
    });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    renderHistory(await response.json());
  } catch (error) {
    console.warn("Не удалось загрузить историю версий:", error);
    if (container) {
      container.innerHTML =
        '<article class="release"><div class="release-body">' +
        '<p>История версий временно недоступна. ' +
        '<a href="https://ota.f1ndle.biz/api/history.json">Открыть JSON</a>.</p>' +
        "</div></article>";
    }
  }
}

function setupCopyButtons() {
  document.querySelectorAll("[data-copy]").forEach((button) => {
    button.addEventListener("click", async () => {
      const sha = button.dataset.sha;
      if (!sha) return;
      try {
        await navigator.clipboard.writeText(sha);
        const previous = button.textContent;
        button.textContent = "Скопировано";
        setTimeout(() => {
          button.textContent = previous;
        }, 1600);
      } catch {
        const code = button.parentElement
          ? button.parentElement.querySelector("[data-sha]")
          : null;
        if (code && window.getSelection) {
          const range = document.createRange();
          range.selectNodeContents(code);
          const selection = window.getSelection();
          selection.removeAllRanges();
          selection.addRange(range);
        }
      }
    });
  });
}

function setupYear() {
  const year = document.getElementById("year");
  if (year) year.textContent = String(new Date().getFullYear());
}

setupCopyButtons();
setupYear();
loadManifest();
loadHistory();
