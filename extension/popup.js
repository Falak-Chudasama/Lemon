async function checkStatus() {
  const statusEl = document.getElementById("conn-status");
  const infoEl = document.getElementById("active-url");

  try {
    const res = await fetch("http://127.0.0.6:10000/api/v1/system/health");
    if (res.ok) {
      statusEl.textContent = "Connected to Lemon Desktop (127.0.0.6:10000)";
      statusEl.style.color = "#FBDB7B";
    } else {
      statusEl.textContent = "Lemon Server Responded with Error";
      statusEl.style.color = "#FF5252";
    }
  } catch (e) {
    statusEl.textContent = "Lemon Server Offline";
    statusEl.style.color = "#A8A29E";
  }

  chrome.tabs.query({ active: true, currentWindow: true }, (tabs) => {
    if (tabs && tabs.length > 0) {
      infoEl.textContent = tabs[0].url || "Empty URL";
    }
  });
}

document.addEventListener("DOMContentLoaded", checkStatus);
