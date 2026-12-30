// Adds an "自動判斷" choice that asks /route which office to use, then lets the
// page's own submit handler do the rest. Removing this file's <script> tag
// restores the original page.
(() => {
    const form = document.getElementById("chat-form");
    const messageInput = document.getElementById("message");
    const submitButton = document.getElementById("submit");
    const statusBox = document.getElementById("status");
    const selector = form.querySelector(".source-selector");
    const officeRadios = [...selector.querySelectorAll("input[name='source']")];

    const autoOption = document.createElement("label");
    autoOption.innerHTML = '<input type="radio" name="source" value=""><span class="pill">自動判斷</span>';
    selector.prepend(autoOption);
    const autoRadio = autoOption.querySelector("input");
    autoRadio.checked = true;

    const panel = document.createElement("section");
    panel.className = "panel";
    panel.hidden = true;
    form.closest(".panel").after(panel);
    messageInput.addEventListener("input", () => { panel.hidden = true; });

    // Capture phase on document: runs before the page's submit handler.
    document.addEventListener("submit", async (event) => {
        if (event.target !== form) {
            return;
        }
        panel.hidden = true;
        if (!autoRadio.checked || !messageInput.value.trim()) {
            return;
        }
        event.preventDefault();
        event.stopPropagation();

        submitButton.disabled = true;
        showStatus("正在判斷由哪個單位回答。");
        try {
            const route = await requestRoute(messageInput.value.trim());
            submitButton.disabled = false;
            if (route.decision === "AUTO") {
                submitTo(route.candidates[0].source);
            } else if (route.decision === "ASK") {
                showCandidates(route.candidates);
            } else {
                showStatus("找不到相關的教務資料。可以換個說法再送出，或在上方直接選擇單位。", true);
            }
        } catch {
            submitButton.disabled = false;
            showStatus("無法自動判斷單位，請在上方直接選擇單位後再送出。", true);
        }
    }, true);

    async function requestRoute(message) {
        const response = await fetch("/route", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ message })
        });
        if (!response.ok) {
            throw new Error(`route failed: ${response.status}`);
        }
        return response.json();
    }

    function submitTo(source) {
        officeRadios.find(radio => radio.value === source).checked = true;
        form.requestSubmit();
    }

    function showCandidates(candidates) {
        const rows = candidates.map(({ source, question }) => {
            const button = document.createElement("button");
            button.type = "button";
            button.textContent = officeRadios.find(radio => radio.value === source).nextElementSibling.textContent;
            button.addEventListener("click", () => submitTo(source));

            const hint = document.createElement("span");
            hint.className = "hint";
            hint.textContent = `最接近的資料：${question}`;

            const row = document.createElement("p");
            row.className = "actions";
            row.append(button, hint);
            return row;
        });

        const title = document.createElement("strong");
        title.textContent = "這題可能由以下單位負責，請選一個。都不是的話，可在上方直接選擇單位。";
        panel.replaceChildren(title, ...rows);
        panel.hidden = false;
        panel.scrollIntoView({ block: "nearest" });
        showStatus("請在下方選擇負責的單位。");
    }

    function showStatus(text, isError = false) {
        statusBox.textContent = text;
        statusBox.className = isError ? "status error" : "status";
    }
})();
