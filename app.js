
const API_URL = "https://jarvis-api.obsidianboythe.workers.dev/";

const output = document.getElementById("consoleOutput");
const input = document.getElementById("commandInput");
const send = document.getElementById("sendButton");

let waiting = false;

function addLine(who, message) {
  const p = document.createElement("p");
  const time = document.createElement("time");

  time.textContent = who;
  p.append(time, document.createTextNode(" " + message));

  output.appendChild(p);
  output.scrollTop = output.scrollHeight;
}

async function handleSend() {
  const message = input.value.trim();

  if (!message || waiting) return;

  addLine("TÚ", message);
  input.value = "";
  waiting = true;
  send.disabled = true;

  addLine("JARVIS", "Procesando solicitud...");

  const loadingLine = output.lastElementChild;

  try {
    const response = await fetch(API_URL, {
      method: "POST",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify({ message })
    });

    const data = await response.json();

    if (!response.ok) {
      throw new Error(data.error || "Error del servidor.");
    }

    loadingLine.lastChild.textContent = " " + data.reply;

  } catch (error) {
    loadingLine.lastChild.textContent =
      " No pude completar la solicitud: " + error.message;

  } finally {
    waiting = false;
    send.disabled = false;
    input.focus();
  }
}

send.addEventListener("click", handleSend);

input.addEventListener("keydown", event => {
  if (event.key === "Enter") handleSend();
});

if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("./sw.js")
      .catch(error => console.error("Service Worker:", error));
  });
}
