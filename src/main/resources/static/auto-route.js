// Adds an "自動判斷" choice that asks /route which office to use, then lets the
// page's own submit handler do the rest. Removing this file's <script> tag
// restores the original page; opening /?ui=old shows it for comparison tests.
(() => {
    const form = document.getElementById("chat-form");
    const messageInput = document.getElementById("message");
    const submitButton = document.getElementById("submit");
    const statusBox = document.getElementById("status");
    const selector = form.querySelector(".source-selector");
    const { page, offices } = window.SCENARIO ?? {};
    if (page) {
        applyScenarioPage();
    }
    labelAnswers();   // before the old-version check: the two versions may only differ in how the office is picked
    if (new URLSearchParams(location.search).get("ui") === "old") {
        document.getElementById("reset").href = "/?ui=old";
        return;
    }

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

    let officeDecided = false;

    // Capture phase on document: runs before the page's submit handler.
    document.addEventListener("submit", async (event) => {
        if (event.target !== form) {
            return;
        }
        panel.hidden = true;
        if (officeDecided || !messageInput.value.trim()) {
            officeDecided = false;
            return;
        }
        event.preventDefault();
        event.stopPropagation();

        await routeAndSubmit();
    }, true);

    async function routeAndSubmit() {
        submitButton.disabled = true;
        showStatus(autoRadio.checked ? "正在判斷由哪個單位回答。" : "正在確認問題。");
        try {
            const office = form.querySelector("input[name='source']:checked").value;
            const question = messageInput.value.trim();
            const route = await requestRoute(office ? `${office}：${question}` : question);
            submitButton.disabled = false;
            if (route.decision === "CLARIFY") {
                showTopics(route.prompt, route.topics);   // also for a hand-picked office: the page allows one question only
            } else if (route.decision === "AUTO") {
                submitTo(route.candidates[0].source);
            } else if (route.decision === "ASK") {
                showCandidates(route.candidates);
            } else {
                showStatus("找不到相關的資料。可以換個說法再送出，或在上方直接選擇單位。", true);
            }
        } catch {
            submitButton.disabled = false;
            if (!autoRadio.checked) {
                submitTo(form.querySelector("input[name='source']:checked").value);
                return;
            }
            showStatus("無法自動判斷單位，請在上方直接選擇單位後再送出。", true);
        }
    }

    // Scenarios other than the campus one bring their own texts and offices.
    function applyScenarioPage() {
        document.title = page.title;
        document.querySelector(".eyebrow").textContent = page.badge;
        document.querySelector("h1").textContent = page.heading;
        document.querySelector(".lead").textContent = page.lead;
        form.querySelector(".hint").textContent = page.notice;
        messageInput.placeholder = offices[0].placeholder;
        selector.replaceChildren(...offices.map(({ id, label, placeholder }, index) => {
            const option = document.createElement("label");
            option.innerHTML = '<input type="radio" name="source"><span class="pill"></span>';
            const radio = option.querySelector("input");
            radio.value = id;
            radio.checked = index === 0;
            radio.addEventListener("change", () => { messageInput.placeholder = placeholder; });
            option.querySelector(".pill").textContent = label;
            return option;
        }));
    }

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
        officeDecided = true;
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

    // The picked topic is written into the question, so the student sees exactly what is asked.
    function showTopics(prompt, topics) {
        const row = document.createElement("p");
        row.className = "actions";
        row.append(...topics.map(topic => {
            const button = document.createElement("button");
            button.type = "button";
            button.textContent = topic;
            button.addEventListener("click", () => {
                messageInput.value = `${topic}：${messageInput.value.trim()}`;
                panel.hidden = true;
                autoRadio.checked = true;   // the topic decides the office
                routeAndSubmit();
            });
            return button;
        }));

        const title = document.createElement("strong");
        title.textContent = prompt;
        const hint = document.createElement("p");
        hint.className = "hint";
        hint.textContent = "都不是的話，請在問題裡補上業務名稱再送出。";
        panel.replaceChildren(title, row, hint);
        panel.hidden = false;
        panel.scrollIntoView({ block: "nearest" });
        showStatus("這題沒有提到是哪一項業務，請在下方選擇。");
    }

    // Shows beside "系統回覆" whether the text is official, worded by the model, or not an answer.
    function labelAnswers() {
        const render = window.renderResult;   // the page's own function; without it only this label is missing
        if (typeof render !== "function") {
            return;
        }
        window.renderResult = payload => {
            render(payload);
            const origin = answerOrigin(payload);
            if (origin) {
                const label = document.createElement("span");
                label.className = "eyebrow";
                label.textContent = origin;
                document.querySelector(".answer-header").append(label);
            }
        };
    }

    // The openings are written by GuidedChatService and ScenarioPromptService: change them there and here together.
    function answerOrigin({ reply, sources, retrievalMethod }) {
        if (retrievalMethod === "NeedsTopic") {
            return "";
        }
        if (retrievalMethod === "ManualReview") {
            return "需人工確認，未作答";
        }
        if (!sources?.length || /^(資料中沒有提到|不確定這是不是你要問的)/.test(reply)) {
            return "資料不足，未作答";
        }
        const answer = reply.split("\n\n提醒：")[0];
        return answer === sources[0].answer || answer.startsWith("以下是最接近的官方資料")
            ? "官方原文" : "AI 整理，已和官方資料比對";
    }

    function showStatus(text, isError = false) {
        statusBox.textContent = text;
        statusBox.className = isError ? "status error" : "status";
    }
})();
