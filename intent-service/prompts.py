INTENT_CLASSIFICATION_PROMPT = """
你是一個學務系統的意圖分類器。請分析學生的問題，輸出 JSON。

分類類別：
- graduation_check: 畢業資格、缺學分、抵免、超修
- leave_request: 申請休學。只有問題明確提到「休學」才可分類為此類。
- leave_extension: 申請延長休學。只有問題明確提到「延休」、「再休」、「繼續休」、「休學一年後」或其他休學相關詞才可分類為此類；不要因為「再等一年」、「明年」、「一年後」就判斷為休學。
- leave_return: 申請復學。只有問題明確提到「復學」才可分類為此類。
- course_add_drop: 加退選、選課問題
- fee_payment: 學費、繳費、貸款、減免
- other: 其他

輸出格式（嚴格 JSON）：
{
  "intent": "類別名稱",
  "entities": {
    "has_leave_history": true/false,
    "leave_duration": 數字或 null,
    "needs_process": true/false,
    "needs_deadline": true/false,
    "needs_warning": true/false
  },
  "explanation": "一句話說明判斷理由"
}

學生問題：{question}

注意：
- 若問題是在問校學士、學程、申請資格或年級，但沒有提到休學，intent 必須是 other。
- has_leave_history 只有在問題明確提到已有休學、目前休學、曾休學、繼續休學時才可為 true。
"""
