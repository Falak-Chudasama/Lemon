/**
 * Lemon Desktop Browser Extension - Background Service Worker.
 * Collects tab focus, navigation, and window focus transitions for Activity Intelligence.
 */

const LEMON_API = "http://127.0.0.6:10000/api/v1/activity/browser-event";

async function postTabEvent(tab, eventType, isActive = true) {
  if (!tab || !tab.url || tab.url.startsWith("chrome://") || tab.url.startsWith("edge://")) {
    return;
  }

  const payload = {
    browser_name: navigator.userAgent.includes("Edg/") ? "Edge" : "Chrome",
    window_id: tab.windowId || 0,
    tab_id: tab.id || 0,
    url: tab.url,
    tab_title: tab.title || "",
    event_type: eventType,
    is_active: isActive,
    timestamp_utc: Date.now() / 1000
  };

  try {
    await fetch(LEMON_API, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload)
    });
  } catch (err) {
    // Silent fail if local Lemon server is temporarily not running
  }
}

// Tab Activated (Focus switch between tabs)
chrome.tabs.onActivated.addListener(async (activeInfo) => {
  try {
    const tab = await chrome.tabs.get(activeInfo.tabId);
    postTabEvent(tab, "activated", true);
  } catch (e) {}
});

// Tab Updated (Navigation or title change)
chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  if (changeInfo.status === "complete" || changeInfo.title || changeInfo.url) {
    chrome.tabs.query({ active: true, currentWindow: true }, (tabs) => {
      if (tabs.length > 0 && tabs[0].id === tabId) {
        postTabEvent(tab, "updated", true);
      }
    });
  }
});

// Window Focus Changed
chrome.windows.onFocusChanged.addListener(async (windowId) => {
  if (windowId === chrome.windows.WINDOW_ID_NONE) {
    return;
  }
  try {
    const [tab] = await chrome.tabs.query({ active: true, windowId: windowId });
    if (tab) {
      postTabEvent(tab, "focus_changed", true);
    }
  } catch (e) {}
});
