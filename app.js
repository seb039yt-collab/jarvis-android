
const API_URL = "https://jarvis-api.obsidianboythe.workers.dev/";

const output = document.getElementById("consoleOutput");
const input = document.getElementById("commandInput");
const send = document.getElementById("sendButton");
const voiceButton = document.getElementById("voiceButton");
const statusText = document.getElementById("statusText");

const isAndroid = !!window.AndroidJarvis;

let waiting = false;
let recognition = null;
let listening = false;
let nativeListening = false;
let nativeState = "STOPPED";

function addLine(who, message) {
  const p = document.createElement("p");
  const time = document.createElement("time");

  time.textContent = who;
  p.append(time, document.createTextNode(" " + message));

  output.appendChild(p);
  output.scrollTop = output.scrollHeight;
}

function speak(message) {
  if (isAndroid) return;

  if (!("speechSynthesis" in window)) return;

  window.speechSynthesis.cancel();

  const utterance = new SpeechSynthesisUtterance(message);
  utterance.lang = "es-CO";
  utterance.rate = 1;
  utterance.pitch = 0.95;
  utterance.volume = 1;

  window.speechSynthesis.speak(utterance);
}

// ======================================
// ESTADO REAL DEL JARVIS EN ANDROID
// ======================================

function updateJarvisState(state) {
  if (!isAndroid) return;

  nativeState = state;

  nativeListening = [
    "STARTING",
    "LISTENING",
    "SPEAKING",
    "PROCESSING"
  ].includes(state);

  switch (state) {
    case "STARTING":
      voiceButton.textContent = "⏳";
      statusText.textContent = "ACTIVANDO ESCUCHA";
      break;

    case "LISTENING":
      voiceButton.textContent = "⏹️";
      statusText.textContent = "ESCUCHANDO";
      break;

    case "SPEAKING":
      voiceButton.textContent = "⏹️";
      statusText.textContent = "JARVIS HABLANDO";
      break;

    case "PROCESSING":
      voiceButton.textContent = "⏹️";
      statusText.textContent = "PROCESANDO";
      break;

    case "ERROR":
      voiceButton.textContent = "🎙️";
      statusText.textContent = "ERROR DE ESCUCHA";
      break;

    case "STOPPED":
    default:
      voiceButton.textContent = "🎙️";
      statusText.textContent = "SISTEMA EN LÍNEA";
      nativeListening = false;
      break;
  }
}

// Android llama esta función cuando cambia el estado.
window.updateJarvisState = updateJarvisState;

function syncNativeState() {
  if (!isAndroid) return;

  try {
    const state = window.AndroidJarvis.getListeningState();
    updateJarvisState(state);
  } catch (error) {
    console.error("No se pudo consultar el estado de JARVIS:", error);
  }
}

// ======================================
// ENVÍO DE MENSAJES
// ======================================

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

  if (isAndroid) {
    try {
      window.AndroidJarvis.sendCommand(message);

      loadingLine.lastChild.textContent =
        " Comando enviado al núcleo de JARVIS.";

      statusText.textContent = "PROCESANDO";

    } catch (error) {
      loadingLine.lastChild.textContent =
        " No se pudo enviar el comando a Android.";

    } finally {
      waiting = false;
      send.disabled = false;
      input.focus();
    }

    return;
  }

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
  if (event.key === "Enter") {
    handleSend();
  }
});

// ======================================
// MICRÓFONO NATIVO DE ANDROID
// ======================================

if (isAndroid) {

  voiceButton.addEventListener("click", () => {

    try {
      if (!nativeListening) {

        updateJarvisState("STARTING");

        window.AndroidJarvis.listenNow();

        addLine(
          "SISTEMA",
          "Activando escucha continua de JARVIS."
        );

      } else {

        window.AndroidJarvis.stopJarvis();

        updateJarvisState("STOPPED");

        addLine(
          "SISTEMA",
          "Escucha de JARVIS detenida."
        );
      }

    } catch (error) {

      addLine(
        "SISTEMA",
        "No se pudo controlar el micrófono nativo."
      );

      syncNativeState();
    }
  });

  // Recuperar el estado al abrir o volver a la aplicación.
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) {
      syncNativeState();
    }
  });

  window.addEventListener("focus", syncNativeState);

  // Consultar el estado inicial.
  window.addEventListener("load", () => {
    syncNativeState();
  });

  // También consultar inmediatamente por si la página ya cargó.
  syncNativeState();

} else {

  // ======================================
  // RECONOCIMIENTO DE VOZ PARA NAVEGADORES
  // ======================================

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
        "Tu navegador no admite reconocimiento de voz."
      );
    });
  }
}

// ======================================
// DETENER VOZ DEL NAVEGADOR CON CLIC DERECHO
// ======================================

voiceButton.addEventListener("contextmenu", event => {
  event.preventDefault();

  if (!isAndroid && window.speechSynthesis) {
    window.speechSynthesis.cancel();
  }
});

// ======================================
// SERVICE WORKER
// ======================================

if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("./sw.js")
      .catch(error => console.error("Service Worker:", error));
  });
}
