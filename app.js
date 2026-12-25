const output = document.getElementById('consoleOutput');
const input = document.getElementById('commandInput');
const send = document.getElementById('sendButton');

function addLine(who, message) {
  const p = document.createElement('p');
  const time = document.createElement('time');
  time.textContent = who;
  p.append(time, document.createTextNode(' ' + message));
  output.appendChild(p);
  output.scrollTop = output.scrollHeight;
}
function handleSend() {
  const message = input.value.trim();
  if (!message) return;
  addLine('TÚ', message);
  addLine('JARVIS', 'He recibido tu mensaje. Mi módulo de inteligencia artificial se conectará en la siguiente fase.');
  input.value = '';
  input.focus();
}
send.addEventListener('click', handleSend);
input.addEventListener('keydown', e => { if (e.key === 'Enter') handleSend(); });

if ('serviceWorker' in navigator && location.protocol.startsWith('http')) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('./sw.js').catch(err => console.log('Service worker:', err));
  });
}
