const HEARTBEAT_MS = 10000;
const SILENCE_MS = 3 * HEARTBEAT_MS;

function frame(command, headers) {
  const lines = Object.entries(headers).map(([name, value]) => `${name}:${value}\n`);
  return `${command}\n${lines.join("")}\n\0`;
}

/** The server sends one frame, or one line break as a heartbeat, per WebSocket message. */
function parse(data) {
  const end = data.indexOf("\n\n");
  return { command: data.slice(0, data.indexOf("\n")), body: data.slice(end + 2).replace(/\0\s*$/, "") };
}

/**
 * Subscribes to one topic over a new connection. Does not reconnect.
 * @param onReady   the subscription is active: later events are not missed
 * @param onMessage a parsed event
 * @param onClose   the connection ended without close(): {rejected, code}. rejected means that the server refused a
 *                  frame, so trying the same again cannot help
 * @returns a function that closes the connection without calling onClose
 */
export function subscribe(topic, { onReady, onMessage, onClose }) {
  const socket = new WebSocket(`${location.protocol === "https:" ? "wss" : "ws"}://${location.host}/ws`);
  let lastHeard = Date.now();
  let ended = false;

  const beat = () => {
    if (socket.readyState === WebSocket.OPEN) socket.send("\n");
  };
  const timer = setInterval(() => {
    if (Date.now() - lastHeard > SILENCE_MS) end({ rejected: false });
    else beat();
  }, HEARTBEAT_MS);

  function close() {
    ended = true;
    clearInterval(timer);
    socket.close();
  }

  /** Does not wait for the close event, which takes long when the network is gone. */
  function end(reason) {
    if (ended) return;
    close();
    onClose(reason);
  }

  socket.addEventListener("open", () => socket.send(frame("CONNECT", {
    "accept-version": "1.2", host: location.hostname, "heart-beat": `${HEARTBEAT_MS},${HEARTBEAT_MS}`,
  })));
  socket.addEventListener("close", (event) => end({ rejected: false, code: event.code }));
  socket.addEventListener("message", ({ data }) => {
    if (ended) return;
    lastHeard = Date.now();
    if (data.trim() === "") {
      beat(); // Browsers slow down the timers of a hidden tab, but not this event.
      return;
    }
    const { command, body } = parse(data);
    if (command === "CONNECTED") {
      socket.send(frame("SUBSCRIBE", { id: "room", destination: topic, receipt: "room" }));
    } else if (command === "RECEIPT") {
      onReady();
    } else if (command === "MESSAGE") {
      onMessage(JSON.parse(body));
    } else if (command === "ERROR") {
      end({ rejected: true });
    }
  });
  return close;
}
