
const API_URL = "https://jarvis-api.obsidianboythe.workers.dev/";

const output = document.getElementById("consoleOutput");
const input = document.getElementById("commandInput");
const send = document.getElementById("sendButton");
const voiceButton = document.getElementById("voiceButton");
const statusText = document.getElementById("statusText");

let waiting = false;
let recognition = null;
let listening = false;

function addLine(who, message) {
  const p = document.createElement("p");
  const time = document.createElement("time");

  time.textContent = who;
  p.append(time, document.createTextNode(" " + message));

  output.appendChild(p);
  output.scrollTop = output.scrollHeight;
}

function speak(message) {
  if (!("speechSynthesis" in window)) return;

  window.speechSynthesis.cancel();

  const utterance = new SpeechSynthesisUtterance(message);
  utterance.lang = "es-CO";
  utterance.rate = 1;
  utterance.pitch = 0.95;
  utterance.volume = 1;

  window.speechSynthesis.speak(utterance);
}

async function handleSend() {
  const message = input.value.trim();

  if (!message || waiting) return;

  if (recognition && listening) {
    recognition.stop();
  }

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

    const reply = data.reply || "No recibí una respuesta válida.";
    loadingLine.lastChild.textContent = " " + reply;

    speak(reply);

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

// RECONOCIMIENTO DE VOZ

const SpeechRecognition =
  window.SpeechRecognition ||
  window.webkitSpeechRecognition;

if (SpeechRecognition) {
  recognition = new SpeechRecognition();

  recognition.lang = "es-CO";
  recognition.continuous = false;
  recognition.interimResults = false;
  recognition.maxAlternatives = 1;

  recognition.onstart = () => {
    listening = true;
    voiceButton.textContent = "⏹️";
    statusText.textContent = "ESCUCHANDO";
    addLine("SISTEMA", "Te estoy escuchando...");
  };

  recognition.onresult = event => {
    const transcript = event.results[0][0].transcript;
    input.value = transcript;
    addLine("SISTEMA", "Voz reconocida: " + transcript);
    handleSend();
  };

  recognition.onerror = event => {
    addLine("SISTEMA", "Error de voz: " + event.error);
  };

  recognition.onend = () => {
    listening = false;
    voiceButton.textContent = "🎙️";
    statusText.textContent = "SISTEMA EN LÍNEA";
  };

  voiceButton.addEventListener("click", () => {
    if (listening) {
      recognition.stop();
      return;
    }

    if (window.speechSynthesis) {
      window.speechSynthesis.cancel();
    }

    try {
      recognition.start();
    } catch (error) {
      addLine("SISTEMA", "No se pudo iniciar el micrófono.");
    }
  });

} else {
  voiceButton.addEventListener("click", () => {
    addLine(
      "SISTEMA",
      "Tu navegador no admite reconocimiento de voz. Prueba con Chrome."
    );
  });
}

// Tocar el micrófono mientras JARVIS habla detiene su voz.
voiceButton.addEventListener("contextmenu", event => {
  event.preventDefault();
  if (window.speechSynthesis) {
    window.speechSynthesis.cancel();
  }
});

if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("./sw.js")
      .catch(error => console.error("Service Worker:", error));
  });
}
