// M1K3 — the 2.0 answer set in the ten translated languages. strings.js holds the approved English
// (answers(), MAC_ANSWER_COPY); this file follows it frame for frame and test_copy.py holds the two together.
//
//   • Register, brain word ("Hirn", "cerebro", "頭脳"…) and feature names are each locale's listing's
//     (macos/fastlane/metadata_ios/<locale>, metadata_mac/<locale>). Brain at Home, Mini and Lil stay as written.
//   • No word for companion, friend or pet; no price word; no model maker; nothing saying nothing goes online.
//   • Voice listens in English only (SpeechLocalePolicy.swift), so every 02 says so.
//   • The plates are not translated: the pictures show English answers, which is what the app does with
//     an English question.
//   • <bdi> isolates a Latin run inside Arabic so bidi can't reorder it.
//
// Signed: Kev + claude-sonnet-5-6, 2026-12-30. Confidence 0.6: rendered and read on contact sheets, not yet
// read by a native speaker of any of the ten.
// Review: Kev + claude-sonnet-5-6, 2026-12-30 — ja/ko Mac-brain: your own Wi-Fi, not a home one (#1057 review). Confidence 0.7.
// Prior: the eyebrows, "please" rule and many lines come from strings.js COPY (the 2026-10 translators' captions).

const FACES = ["Fox", "Gecko", "Inkfish", "Colobus"];
const b = (s) => `<bdi>${s}</bdi>`;

// One table per language: `phone(device, os)` for iPhone, iPad and the Duo (which is an iPhone), `mac` for the Mac.
const L10N = {
  "de-DE": {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "KI auf dem Gerät · auch ohne Empfang", h1: "Lokale KI,<br>die offline<br>läuft." },
      "02_voice": { eyebrow: `Sprachmodus auf Englisch · ${d}`, h1: "Du sprichst.<br><dim>M1K3 antwortet.</dim>" },
      "03_pdfs-photos": { eyebrow: "Dateien · Fotos · auf dem Gerät", h1: "Frag deine<br>PDFs und Fotos.", sub: `Für Fotos braucht es das Hirn Lil, oder Mini ab ${os}&nbsp;27.` },
      "04_web": { eyebrow: "Websuche · mit Quellen", h1: "Schlägt nach,<br><dim>wenn du<br>online bist.</dim>" },
      "05_memories": { eyebrow: "Gedächtnis · auf dem Gerät", h1: "Mit Gedächtnis.<br><dim>Du kannst jede<br>Erinnerung lesen.</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "Leih dir das<br>Hirn vom Mac.", sub: "Ein größeres Modell auf deinem Mac antwortet. Über dein eigenes WLAN, verschlüsselt." },
      "07_private": { eyebrow: "Privat aus Prinzip", h1: "Kein Konto.<br>Kein Abo.", sub: "Apples Datenschutzangabe zu M1K3: Keine Daten erfasst." },
      "08_faces": { eyebrow: "3D-Gesichter · jederzeit wechseln", h1: "Wähl ein<br>Gesicht.", tiles: FACES },
      "09_brains": { eyebrow: "Lokales LLM · Modelle auf dem Gerät", h1: `Wähl ein Hirn.<br><dim>Es läuft auf<br>deinem ${d}.</dim>`, sub: `Welche du wählen kannst, hängt vom Arbeitsspeicher deines ${d}s ab.` },
    }),
    mac: {
      "01_offline": { eyebrow: "KI auf dem Gerät · kein Konto", h1: "Lokale KI,<br>die offline<br>läuft." },
      "02_voice": { eyebrow: "Sprachmodus auf Englisch · Mac", h1: "Du sprichst.<br><dim>M1K3 antwortet.</dim>" },
      "03_notes-pdfs": { eyebrow: "Notizen · PDFs · auf dem Gerät", h1: "Frag deine<br>PDFs und<br>Notizen.", sub: "Antworten aus deinen eigenen Dateien, auf deinem&nbsp;Mac." },
      "04_web": { eyebrow: "Websuche · mit Quellen", h1: "Schlägt nach,<br><dim>wenn du<br>online bist.</dim>" },
      "05_memories": { eyebrow: "Gedächtnis · auf dem Gerät", h1: "Mit Gedächtnis.<br><dim>Du kannst jede<br>Erinnerung lesen.</dim>" },
      "06_brains": { eyebrow: "Lokales LLM · Modelle auf dem Gerät", h1: "Wähl ein Hirn.<br><dim>Es läuft auf<br>deinem Mac.</dim>", sub: "Welche du wählen kannst, hängt vom Arbeitsspeicher deines&nbsp;Macs&nbsp;ab." },
      "07_private": { eyebrow: "Privat aus Prinzip", h1: "Kein Konto.<br>Kein Tracking.<br><dim>Du bestimmst,<br>was online geht.</dim>", sub: "Apples Datenschutzangabe zu M1K3: Keine&nbsp;Daten&nbsp;erfasst." },
      "08_faces": { eyebrow: "3D-Gesichter · jederzeit wechseln", h1: "Wähl ein<br>Gesicht.", tiles: FACES },
      "09_sky": { eyebrow: "Gedächtnis · auf dem Gerät", h1: "Dein Gedächtnis<br><dim>als Sternbild.</dim>", sub: "Jeder Punkt ist etwas, das M1K3 sich gemerkt&nbsp;hat." },
      "10_you-approve": { eyebrow: "Agent-Skripte · auf diesem Mac", h1: "M1K3 schlägt vor.<br><dim>Du gibst frei.</dim>", sub: "Es laufen nur genau die Bytes, die du freigegeben&nbsp;hast." },
    },
  },
  "es-ES": {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "IA en el dispositivo · sin cobertura", h1: "IA local<br>que funciona<br>sin conexión." },
      "02_voice": { eyebrow: `Voz en inglés · en tu ${d}`, h1: "Háblale.<br><dim>Te responde<br>en voz alta.</dim>" },
      "03_pdfs-photos": { eyebrow: "Archivos · fotos · en el dispositivo", h1: "Pregunta a tus<br>PDF y fotos.", sub: `Para las fotos hace falta el cerebro Lil, o Mini en ${os}&nbsp;27.` },
      "04_web": { eyebrow: "Búsqueda web · con fuentes", h1: "Busca en la web<br><dim>cuando tienes<br>internet.</dim>" },
      "05_memories": { eyebrow: "Memoria · en el dispositivo", h1: "Tiene memoria.<br><dim>Y puedes leer<br>cada recuerdo.</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "Usa el cerebro<br>de tu Mac.", sub: "Responde un modelo más grande en tu Mac. Por tu propia wifi y cifrado." },
      "07_private": { eyebrow: "Privado por diseño", h1: "Sin cuenta.<br>Sin suscripción.", sub: "Etiqueta de Apple para M1K3: Datos no recopilados." },
      "08_faces": { eyebrow: "Caras 3D · cambia cuando quieras", h1: "Elige<br>una cara.", tiles: FACES },
      "09_brains": { eyebrow: "LLM local · modelos en el dispositivo", h1: `Elige un cerebro.<br><dim>Funciona en<br>tu ${d}.</dim>`, sub: `Cuáles puedes elegir depende de la memoria de tu ${d}.` },
    }),
    mac: {
      "01_offline": { eyebrow: "IA en el dispositivo · sin cuenta", h1: "IA local<br>que funciona<br>sin conexión." },
      "02_voice": { eyebrow: "Voz en inglés · en tu Mac", h1: "Háblale.<br><dim>Te responde<br>en voz alta.</dim>" },
      "03_notes-pdfs": { eyebrow: "Notas · PDF · en el dispositivo", h1: "Pregunta a<br>tus PDF<br>y notas.", sub: "Respuestas de tus propios archivos, en tu&nbsp;Mac." },
      "04_web": { eyebrow: "Búsqueda web · con fuentes", h1: "Busca en la web<br><dim>cuando tienes<br>internet.</dim>" },
      "05_memories": { eyebrow: "Memoria · en el dispositivo", h1: "Tiene memoria.<br><dim>Y puedes leer<br>cada recuerdo.</dim>" },
      "06_brains": { eyebrow: "LLM local · modelos en el dispositivo", h1: "Elige un cerebro.<br><dim>Funciona en<br>tu Mac.</dim>", sub: "Cuáles puedes elegir depende de la memoria de tu&nbsp;Mac." },
      "07_private": { eyebrow: "Privado por diseño", h1: "Sin cuenta.<br>Sin rastreo.<br><dim>Tú decides qué<br>sale a internet.</dim>", sub: "Etiqueta de Apple para M1K3: Datos&nbsp;no&nbsp;recopilados." },
      "08_faces": { eyebrow: "Caras 3D · cambia cuando quieras", h1: "Elige<br>una cara.", tiles: FACES },
      "09_sky": { eyebrow: "Memoria · en el dispositivo", h1: "Tu memoria,<br><dim>como un cielo.</dim>", sub: "Cada punto es algo que&nbsp;recuerda." },
      "10_you-approve": { eyebrow: "Scripts del agente · en este Mac", h1: "Propone.<br><dim>Tú apruebas.</dim>", sub: "Solo se ejecutan los bytes exactos que&nbsp;apruebas." },
    },
  },
  "es-MX": {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "IA en el dispositivo · sin señal", h1: "IA local<br>que funciona<br>sin internet." },
      "02_voice": { eyebrow: `Voz en inglés · en tu ${d}`, h1: "Háblale.<br><dim>Te responde<br>en voz alta.</dim>" },
      "03_pdfs-photos": { eyebrow: "Archivos · fotos · en el dispositivo", h1: "Pregunta a tus<br>PDF y fotos.", sub: `Para las fotos necesitas el cerebro Lil, o Mini en ${os}&nbsp;27.` },
      "04_web": { eyebrow: "Búsqueda web · con fuentes", h1: "Busca en la web<br><dim>cuando tienes<br>internet.</dim>" },
      "05_memories": { eyebrow: "Memoria · en el dispositivo", h1: "Tiene memoria.<br><dim>Puedes leer<br>cada recuerdo.</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "Toma prestado<br>el cerebro<br>de tu Mac.", sub: "Responde un modelo más grande en tu Mac. Por tu propia red Wi-Fi y cifrado." },
      "07_private": { eyebrow: "Privada por diseño", h1: "Sin cuenta.<br>Sin suscripción.", sub: "Etiqueta de Apple para M1K3: Datos no recopilados." },
      "08_faces": { eyebrow: "Caras 3D · cambia cuando quieras", h1: "Elige<br>una cara.", tiles: FACES },
      "09_brains": { eyebrow: "LLM local · modelos en el dispositivo", h1: `Elige un cerebro.<br><dim>Funciona en<br>tu ${d}.</dim>`, sub: `Cuáles puedes elegir depende de la memoria de tu ${d}.` },
    }),
    mac: {
      "01_offline": { eyebrow: "IA en el dispositivo · sin cuenta", h1: "IA local<br>que funciona<br>sin internet." },
      "02_voice": { eyebrow: "Voz en inglés · en tu Mac", h1: "Háblale.<br><dim>Te responde<br>en voz alta.</dim>" },
      "03_notes-pdfs": { eyebrow: "Notas · PDF · en el dispositivo", h1: "Pregunta a<br>tus PDF<br>y notas.", sub: "Respuestas con base en tus propios archivos, en tu&nbsp;Mac." },
      "04_web": { eyebrow: "Búsqueda web · con fuentes", h1: "Busca en la web<br><dim>cuando tienes<br>internet.</dim>" },
      "05_memories": { eyebrow: "Memoria · en el dispositivo", h1: "Tiene memoria.<br><dim>Puedes leer<br>cada recuerdo.</dim>" },
      "06_brains": { eyebrow: "LLM local · modelos en el dispositivo", h1: "Elige un cerebro.<br><dim>Funciona en<br>tu Mac.</dim>", sub: "Cuáles puedes elegir depende de la memoria de tu&nbsp;Mac." },
      "07_private": { eyebrow: "Privada por diseño", h1: "Sin cuenta.<br>Sin rastreo.<br><dim>Tú decides qué<br>sale a internet.</dim>", sub: "Etiqueta de Apple para M1K3: Datos&nbsp;no&nbsp;recopilados." },
      "08_faces": { eyebrow: "Caras 3D · cambia cuando quieras", h1: "Elige<br>una cara.", tiles: FACES },
      "09_sky": { eyebrow: "Memoria · en el dispositivo", h1: "Tu memoria,<br><dim>como un cielo.</dim>", sub: "Cada punto es algo que&nbsp;recuerda." },
      "10_you-approve": { eyebrow: "Scripts del agente · en esta Mac", h1: "La IA propone.<br><dim>Tú apruebas.</dim>", sub: "Solo se ejecutan los bytes exactos que&nbsp;aprobaste." },
    },
  },
  "fr-FR": {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "IA sur l’appareil · même sans réseau", h1: "Une IA locale<br>qui marche<br>hors ligne." },
      "02_voice": { eyebrow: `Voix en anglais · sur ton ${d}`, h1: "Parle-lui.<br><dim>Il répond<br>à voix haute.</dim>" },
      "03_pdfs-photos": { eyebrow: "Fichiers · photos · sur l’appareil", h1: "Interroge tes<br>PDF et photos.", sub: `Pour les photos, il faut le cerveau Lil, ou Mini sous ${os}&nbsp;27.` },
      "04_web": { eyebrow: "Recherche web · sources affichées", h1: "Il cherche<br><dim>quand tu es<br>en ligne.</dim>" },
      "05_memories": { eyebrow: "Mémoire · sur l’appareil", h1: "Il se souvient.<br><dim>Tu peux lire<br>chaque souvenir.</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "Emprunte<br>le cerveau<br>de ton Mac.", sub: "Un plus grand modèle répond, sur ton Mac. Via ton propre Wi-Fi, chiffré." },
      "07_private": { eyebrow: "Privée par design", h1: "Sans compte.<br>Sans abonnement.", sub: "Étiquette Apple de M1K3&nbsp;: Données non collectées." },
      "08_faces": { eyebrow: "Visages 3D · change à tout moment", h1: "Choisis<br>un visage.", tiles: FACES },
      "09_brains": { eyebrow: "LLM local · modèles sur l’appareil", h1: `Choisis<br>ton cerveau.<br><dim>Il tourne sur<br>ton ${d}.</dim>`, sub: `Ceux que tu peux choisir dépendent de la mémoire de ton ${d}.` },
    }),
    mac: {
      "01_offline": { eyebrow: "IA sur l’appareil · sans compte", h1: "Une IA locale<br>qui marche<br>hors ligne." },
      "02_voice": { eyebrow: "Voix en anglais · sur ton Mac", h1: "Parle-lui.<br><dim>Il répond<br>à voix haute.</dim>" },
      "03_notes-pdfs": { eyebrow: "Notes · PDF · sur l’appareil", h1: "Interroge<br>tes PDF<br>et notes.", sub: "Des réponses tirées de tes fichiers, sur ton&nbsp;Mac." },
      "04_web": { eyebrow: "Recherche web · sources affichées", h1: "Il cherche<br><dim>quand tu es<br>en ligne.</dim>" },
      "05_memories": { eyebrow: "Mémoire · sur l’appareil", h1: "Il se souvient.<br><dim>Tu peux lire<br>chaque souvenir.</dim>" },
      "06_brains": { eyebrow: "LLM local · modèles sur l’appareil", h1: "Choisis<br>ton cerveau.<br><dim>Il tourne sur<br>ton Mac.</dim>", sub: "Ceux que tu peux choisir dépendent de la mémoire de ton&nbsp;Mac." },
      "07_private": { eyebrow: "Privée par design", h1: "Sans compte.<br>Sans pistage.<br><dim>Tu choisis ce<br>qui va en ligne.</dim>", sub: "Étiquette Apple de M1K3&nbsp;: Données&nbsp;non&nbsp;collectées." },
      "08_faces": { eyebrow: "Visages 3D · change à tout moment", h1: "Choisis<br>un visage.", tiles: FACES },
      "09_sky": { eyebrow: "Mémoire · sur l’appareil", h1: "Ta mémoire,<br><dim>en ciel étoilé.</dim>", sub: "Chaque point est une chose dont il se&nbsp;souvient." },
      "10_you-approve": { eyebrow: "Scripts d’agent · sur ce Mac", h1: "Il propose.<br><dim>Tu approuves.</dim>", sub: "Seul ce que tu as approuvé, à l’octet près, s’exécute." },
    },
  },
  ja: {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "オンデバイスAI · 電波がなくても", h1: "オフラインで<br>使える<br>ローカルAI。" },
      "02_voice": { eyebrow: `音声会話（英語） · ${d}で`, h1: "話しかけて。<br><dim>声で答える。</dim>" },
      "03_pdfs-photos": { eyebrow: "ファイル · 写真 · オンデバイス", h1: "PDFと写真に<br>質問できる。", sub: `写真にはLilの頭脳か、${os} 27のMiniが必要。` },
      "04_web": { eyebrow: "ウェブ検索 · 出典を表示", h1: "オンラインなら<br><dim>ウェブで<br>調べる。</dim>" },
      "05_memories": { eyebrow: "記憶 · オンデバイス", h1: "覚えている。<br><dim>記憶はすべて<br>読める。</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "Macの頭脳を<br>借りる。", sub: "Macにあるもっと大きなモデルが答える。自分のWi-Fiで、暗号化して。" },
      "07_private": { eyebrow: "プライバシー重視の設計", h1: "アカウント不要。<br>サブスクなし。", sub: "M1K3のAppleのラベル：データの収集なし。" },
      "08_faces": { eyebrow: "3Dの顔 · いつでも変更", h1: "顔を選ぶ。", tiles: FACES },
      "09_brains": { eyebrow: "ローカルLLM · オンデバイスのモデル", h1: `頭脳を選ぶ。<br><dim>${d}の中で<br>動く。</dim>`, sub: `選べる頭脳は、${d}のメモリによって変わる。` },
    }),
    mac: {
      "01_offline": { eyebrow: "オンデバイスAI · アカウント不要", h1: "オフラインで<br>使える<br>ローカルAI。" },
      "02_voice": { eyebrow: "音声会話（英語） · Macで", h1: "話しかけて。<br><dim>声で答える。</dim>" },
      "03_notes-pdfs": { eyebrow: "メモ · PDF · オンデバイス", h1: "PDFやメモに<br>質問できる。", sub: "答えは自分のファイルから、Macの中で。" },
      "04_web": { eyebrow: "ウェブ検索 · 出典を表示", h1: "オンラインなら<br><dim>ウェブで<br>調べる。</dim>" },
      "05_memories": { eyebrow: "記憶 · オンデバイス", h1: "覚えている。<br><dim>記憶はすべて<br>読める。</dim>" },
      "06_brains": { eyebrow: "ローカルLLM · オンデバイスのモデル", h1: "頭脳を選ぶ。<br><dim>Macの中で<br>動く。</dim>", sub: "選べる頭脳は、Macのメモリによって変わる。" },
      "07_private": { eyebrow: "プライバシー重視の設計", h1: "アカウント不要。<br>追跡なし。<br><dim>ネットに出すものは<br>自分で選ぶ。</dim>", sub: "M1K3のAppleのラベル：データの収集なし。" },
      "08_faces": { eyebrow: "3Dの顔 · いつでも変更", h1: "顔を選ぶ。", tiles: FACES },
      "09_sky": { eyebrow: "記憶 · オンデバイス", h1: "あなたの記憶を、<br><dim>星空に。</dim>", sub: "点のひとつひとつが、覚えていること。" },
      "10_you-approve": { eyebrow: "エージェントスクリプト · このMacで", h1: "提案はAI。<br><dim>承認はあなた。</dim>", sub: "実行されるのは、あなたが承認したとおりのコードだけ。1バイトも違わずに。" },
    },
  },
  ko: {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "온디바이스 AI · 신호 없어도 돼", h1: "오프라인에서<br>작동하는<br>로컬 AI." },
      "02_voice": { eyebrow: `실시간 음성(영어) · 네 ${d}에서`, h1: "말로 물어봐.<br><dim>음성으로 답해.</dim>" },
      "03_pdfs-photos": { eyebrow: "파일 · 사진 · 온디바이스", h1: "PDF와 사진에<br>물어봐.", sub: `사진에는 Lil 두뇌나 ${os} 27의 Mini가 필요해.` },
      "04_web": { eyebrow: "웹 검색 · 출처 표시", h1: "온라인일 땐<br><dim>웹에서<br>찾아 줄게.</dim>" },
      "05_memories": { eyebrow: "기억 · 온디바이스", h1: "기억하는 AI.<br><dim>모든 기억을<br>직접 읽어 봐.</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "Mac의 두뇌를<br>빌려 써.", sub: "네 Mac의 더 큰 모델이 답해. 네 Wi-Fi로, 암호화해서." },
      "07_private": { eyebrow: "프라이버시 중심 설계", h1: "계정 없음.<br>구독 없음.", sub: "M1K3의 Apple 라벨: 데이터가 수집되지 않음." },
      "08_faces": { eyebrow: "3D 얼굴 · 언제든 바꿔", h1: "얼굴을 골라.", tiles: FACES },
      "09_brains": { eyebrow: "로컬 LLM · 온디바이스 모델", h1: `두뇌를 골라.<br><dim>네 ${d}에서<br>돌아가.</dim>`, sub: `고를 수 있는 두뇌는 ${d} 메모리에 따라 달라.` },
    }),
    mac: {
      "01_offline": { eyebrow: "온디바이스 AI · 계정 없음", h1: "오프라인에서<br>작동하는<br>로컬 AI." },
      "02_voice": { eyebrow: "실시간 음성(영어) · 네 Mac에서", h1: "말로 물어봐.<br><dim>음성으로 답해.</dim>" },
      "03_notes-pdfs": { eyebrow: "메모 · PDF · 온디바이스", h1: "PDF와 메모에<br>물어봐.", sub: "네 파일에서 찾은 답, 네&nbsp;Mac에서." },
      "04_web": { eyebrow: "웹 검색 · 출처 표시", h1: "온라인일 땐<br><dim>웹에서<br>찾아 줄게.</dim>" },
      "05_memories": { eyebrow: "기억 · 온디바이스", h1: "기억하는 AI.<br><dim>모든 기억을<br>직접 읽어 봐.</dim>" },
      "06_brains": { eyebrow: "로컬 LLM · 온디바이스 모델", h1: "두뇌를 골라.<br><dim>네 Mac에서<br>돌아가.</dim>", sub: "고를 수 있는 두뇌는 Mac 메모리에 따라 달라." },
      "07_private": { eyebrow: "프라이버시 중심 설계", h1: "계정 없음.<br>추적 없음.<br><dim>온라인에 갈 건<br>네가 정해.</dim>", sub: "M1K3의 Apple 라벨: 데이터가 수집되지 않음." },
      "08_faces": { eyebrow: "3D 얼굴 · 언제든 바꿔", h1: "얼굴을 골라.", tiles: FACES },
      "09_sky": { eyebrow: "기억 · 온디바이스", h1: "너의 기억이<br><dim>밤하늘이 돼.</dim>", sub: "점 하나하나가 M1K3가 기억하는 것." },
      "10_you-approve": { eyebrow: "에이전트 스크립트 · 이 Mac에서", h1: "제안은 AI가.<br><dim>승인은 네가.</dim>", sub: "네가 승인한 바이트 그대로만 실행돼." },
    },
  },
  "pt-BR": {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "IA no aparelho · não precisa de sinal", h1: "IA local<br>que funciona<br>offline." },
      "02_voice": { eyebrow: `Voz em inglês · no seu ${d}`, h1: "Fale com ele.<br><dim>Ele responde<br>em voz alta.</dim>" },
      "03_pdfs-photos": { eyebrow: "Arquivos · fotos · no aparelho", h1: "Consulte seus<br>PDFs e fotos.", sub: `Para fotos, é preciso o cérebro Lil, ou o Mini no ${os}&nbsp;27.` },
      "04_web": { eyebrow: "Busca na web · com fontes", h1: "Ele pesquisa<br><dim>quando você<br>está online.</dim>" },
      "05_memories": { eyebrow: "Memória · no aparelho", h1: "Ele lembra.<br><dim>Você pode ler<br>cada lembrança.</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "Use o cérebro<br>do seu Mac.", sub: "Um modelo maior no seu Mac responde. Pela sua rede Wi-Fi, com criptografia." },
      "07_private": { eyebrow: "Privada por design", h1: "Sem conta.<br>Sem assinatura.", sub: "Rótulo da Apple para o M1K3: Dados não coletados." },
      "08_faces": { eyebrow: "Rostos 3D · troque quando quiser", h1: "Escolha<br>um rosto.", tiles: FACES },
      "09_brains": { eyebrow: "LLM local · modelos no aparelho", h1: `Escolha<br>um cérebro.<br><dim>Ele roda no<br>seu ${d}.</dim>`, sub: `Quais você pode escolher depende da memória do seu ${d}.` },
    }),
    mac: {
      "01_offline": { eyebrow: "IA no dispositivo · sem conta", h1: "IA local<br>que funciona<br>offline." },
      "02_voice": { eyebrow: "Voz em inglês · no seu Mac", h1: "Fale com ele.<br><dim>Ele responde<br>em voz alta.</dim>" },
      "03_notes-pdfs": { eyebrow: "Notas · PDFs · no dispositivo", h1: "Consulte<br>seus PDFs<br>e notas.", sub: "Respostas dos seus próprios arquivos, no seu&nbsp;Mac." },
      "04_web": { eyebrow: "Busca na web · com fontes", h1: "Ele pesquisa<br><dim>quando você<br>está online.</dim>" },
      "05_memories": { eyebrow: "Memória · no dispositivo", h1: "Ele lembra.<br><dim>Você pode ler<br>cada lembrança.</dim>" },
      "06_brains": { eyebrow: "LLM local · modelos no dispositivo", h1: "Escolha<br>um cérebro.<br><dim>Ele roda no<br>seu Mac.</dim>", sub: "Quais você pode escolher depende da memória do seu&nbsp;Mac." },
      "07_private": { eyebrow: "Privada por design", h1: "Sem conta.<br>Sem rastreamento.<br><dim>Você escolhe o<br>que vai online.</dim>", sub: "Rótulo da Apple para o M1K3: Dados&nbsp;não&nbsp;coletados." },
      "08_faces": { eyebrow: "Rostos 3D · troque quando quiser", h1: "Escolha<br>um rosto.", tiles: FACES },
      "09_sky": { eyebrow: "Memória · no dispositivo", h1: "Sua memória,<br><dim>como um céu.</dim>", sub: "Cada ponto é algo de que ele se&nbsp;lembra." },
      "10_you-approve": { eyebrow: "Scripts de agente · neste Mac", h1: "Ele propõe.<br><dim>Você aprova.</dim>", sub: "Só rodam os bytes exatos que você&nbsp;aprovou." },
    },
  },
  "zh-Hans": {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "端侧 AI · 无需信号", h1: "离线<br>也能用的<br>本地 AI。" },
      "02_voice": { eyebrow: `语音对话（英语）· 在 ${d} 上`, h1: "开口就聊。<br><dim>它会语音回话。</dim>" },
      "03_pdfs-photos": { eyebrow: "文件 · 照片 · 设备端", h1: "问问你的<br>PDF 和照片。", sub: `看照片需要 Lil 大脑，或 ${os} 27 上的 Mini。` },
      "04_web": { eyebrow: "网页搜索 · 显示来源", h1: "联网时，<br><dim>它会上网<br>查资料。</dim>" },
      "05_memories": { eyebrow: "记忆 · 设备端", h1: "它会记住。<br><dim>每条记忆<br>你都能看。</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "借用 Mac<br>的大脑。", sub: "由 Mac 上更大的模型回答。<br>走你自己的 Wi-Fi，全程加密。" },
      "07_private": { eyebrow: "天生私密", h1: "无需账户。<br>无需订阅。", sub: "M1K3 的 Apple 隐私标签：未收集数据。" },
      "08_faces": { eyebrow: "3D 面孔 · 随时更换", h1: "选一张脸。", tiles: ["狐狸", "壁虎", "墨鱼", "疣猴"] },
      "09_brains": { eyebrow: "本地 LLM · 端侧模型", h1: `挑个大脑。<br><dim>就在你的<br>${d} 上运行。</dim>`, sub: `能选哪些，取决于 ${d} 的内存。` },
    }),
    mac: {
      "01_offline": { eyebrow: "端侧 AI · 无需账户", h1: "离线<br>也能用的<br>本地 AI。" },
      "02_voice": { eyebrow: "语音对话（英语）· 在 Mac 上", h1: "开口就聊。<br><dim>它会语音回话。</dim>" },
      "03_notes-pdfs": { eyebrow: "笔记 · PDF · 设备端", h1: "问问你的<br>PDF 和笔记。", sub: "答案来自你自己的文件，就在 Mac 上。" },
      "04_web": { eyebrow: "网页搜索 · 显示来源", h1: "联网时，<br><dim>它会上网<br>查资料。</dim>" },
      "05_memories": { eyebrow: "记忆 · 设备端", h1: "它会记住。<br><dim>每条记忆<br>你都能看。</dim>" },
      "06_brains": { eyebrow: "本地 LLM · 端侧模型", h1: "挑个大脑。<br><dim>就在你的<br>Mac 上运行。</dim>", sub: "能选哪些，取决于 Mac 的内存。" },
      "07_private": { eyebrow: "天生私密", h1: "无需账户。<br>没有追踪。<br><dim>什么能联网，<br>由你决定。</dim>", sub: "M1K3 的 Apple 隐私标签：未收集数据。" },
      "08_faces": { eyebrow: "3D 面孔 · 随时更换", h1: "选一张脸。", tiles: ["狐狸", "壁虎", "墨鱼", "疣猴"] },
      "09_sky": { eyebrow: "记忆 · 设备端", h1: "你的记忆，<br><dim>化作星空。</dim>", sub: "每个光点都是它记住的一件事。" },
      "10_you-approve": { eyebrow: "智能体脚本 · 在这台 Mac 上", h1: "智能体提议。<br><dim>你来批准。</dim>", sub: "只运行你批准过的原样内容，一个字节都不差。" },
    },
  },
  ru: {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "ИИ на устройстве · сеть не нужна", h1: "Локальный<br>ИИ без<br>интернета." },
      "02_voice": { eyebrow: `Голос на английском · на ${d}`, h1: "Скажи вслух.<br><dim>Он ответит.</dim>" },
      "03_pdfs-photos": { eyebrow: "Файлы · фото · на устройстве", h1: "Спроси про<br>PDF и фото.", sub: `Для фото нужен мозг Lil или Mini на ${os}&nbsp;27.` },
      "04_web": { eyebrow: "Веб-поиск · с источниками", h1: "Ищет в сети,<br><dim>когда есть<br>интернет.</dim>" },
      "05_memories": { eyebrow: "Память · на устройстве", h1: "Он помнит.<br><dim>Читай каждое<br>воспоминание.</dim>" },
      "06_mac-brain": { eyebrow: `Brain at Home · Mac + ${d}`, h1: "Займи мозг<br>у своего Mac.", sub: "Отвечает модель побольше на твоём Mac. По твоему Wi-Fi, с шифрованием." },
      "07_private": { eyebrow: "Приватность по замыслу", h1: "Без аккаунта.<br>Без подписки.", sub: "Метка Apple для M1K3: «Данные не&nbsp;собираются»." },
      "08_faces": { eyebrow: "3D-лица · меняй когда угодно", h1: "Выбери<br>лицо.", tiles: ["Лис", "Геккон", "Каракатица", "Колобус"] },
      "09_brains": { eyebrow: "Локальная LLM · на устройстве", h1: `Выбери мозг.<br><dim>Он работает<br>на ${d}.</dim>`, sub: `Какие можно выбрать, зависит от памяти твоего ${d}.` },
    }),
    mac: {
      "01_offline": { eyebrow: "ИИ на устройстве · без аккаунта", h1: "Локальный<br>ИИ без<br>интернета." },
      "02_voice": { eyebrow: "Голос на английском · на Mac", h1: "Скажи вслух.<br><dim>Он ответит.</dim>" },
      "03_notes-pdfs": { eyebrow: "Заметки · PDF · на устройстве", h1: "Спроси<br>про PDF<br>и заметки.", sub: "Ответы по твоим файлам, прямо на&nbsp;Mac." },
      "04_web": { eyebrow: "Веб-поиск · с источниками", h1: "Ищет в сети,<br><dim>когда есть<br>интернет.</dim>" },
      "05_memories": { eyebrow: "Память · на устройстве", h1: "Он помнит.<br><dim>Читай каждое<br>воспоминание.</dim>" },
      "06_brains": { eyebrow: "Локальная LLM · на устройстве", h1: "Выбери мозг.<br><dim>Он работает<br>на Mac.</dim>", sub: "Какие можно выбрать, зависит от памяти твоего&nbsp;Mac." },
      "07_private": { eyebrow: "Приватность по замыслу", h1: "Без аккаунта.<br>Без слежки.<br><dim>Что уходит<br>в сеть,<br>выбираешь ты.</dim>", sub: "Метка Apple для M1K3: «Данные не&nbsp;собираются»." },
      "08_faces": { eyebrow: "3D-лица · меняй когда угодно", h1: "Выбери<br>лицо.", tiles: ["Лис", "Геккон", "Каракатица", "Колобус"] },
      "09_sky": { eyebrow: "Память · на устройстве", h1: "Твоя память —<br><dim>звёздное небо.</dim>", sub: "Каждая точка — то, что он&nbsp;помнит." },
      "10_you-approve": { eyebrow: "Скрипты агента · на этом Mac", h1: "Он предлагает.<br><dim>Решаешь ты.</dim>", sub: "Запускается только одобренное тобой — байт в&nbsp;байт." },
    },
  },
  "ar-SA": {
    phone: (d, os) => ({
      "01_offline": { eyebrow: "ذكاء على الجهاز · دون تغطية", h1: "ذكاء اصطناعي<br>محلي يعمل<br>بلا إنترنت." },
      "02_voice": { eyebrow: `صوت مباشر بالإنجليزية · على ${b(d)}`, h1: "تحدّث إليه.<br><dim>ويرد بصوته.</dim>" },
      "03_pdfs-photos": { eyebrow: "ملفات · صور · على الجهاز", h1: `اسأل ملفات ${b("PDF")}<br>وصورك.`, sub: `الصور تحتاج إلى عقل ${b("Lil")}، أو ${b("Mini")} على ${b(`${os} 27`)}.` },
      "04_web": { eyebrow: "بحث في الويب · مع المصادر", h1: "يبحث في الويب<br><dim>عندما تكون<br>متصلًا.</dim>" },
      "05_memories": { eyebrow: "ذاكرة · على الجهاز", h1: "يتذكر.<br><dim>ويمكنك قراءة<br>كل ذكرى.</dim>" },
      "06_mac-brain": { eyebrow: `${b("Brain at Home")} · ${b("Mac")} + ${b(d)}`, h1: `استعر عقل<br>جهاز ${b("Mac")}.`, sub: `يجيبك نموذج أكبر على جهاز ${b("Mac")}. عبر شبكة ${b("Wi-Fi")} الخاصة بك، وبتشفير.` },
      "07_private": { eyebrow: "خصوصية بالتصميم", h1: "بلا حساب.<br>بلا اشتراك.", sub: `ملصق ${b("Apple")} لتطبيق ${b("M1K3")}: «لا تُجمع أي بيانات».` },
      "08_faces": { eyebrow: "وجوه ثلاثية الأبعاد · بدّلها متى شئت", h1: "اختر وجهًا.", tiles: ["الثعلب", "السحلية", "الحبّار", "الكولوبس"] },
      "09_brains": { eyebrow: `${b("LLM")} محلي · نماذج على الجهاز`, h1: `اختر عقلك.<br><dim>يعمل على<br>جهازك ${b(d)}.</dim>`, sub: `ما يمكنك اختياره يعتمد على ذاكرة ${b(d)} لديك.` },
    }),
    mac: {
      "01_offline": { eyebrow: "ذكاء على الجهاز · بلا حساب", h1: "ذكاء اصطناعي<br>محلي يعمل<br>بلا إنترنت." },
      "02_voice": { eyebrow: `صوت مباشر بالإنجليزية · على ${b("Mac")}`, h1: "تحدّث إليه.<br><dim>ويرد بصوته.</dim>" },
      "03_notes-pdfs": { eyebrow: `ملاحظات · ${b("PDF")} · على الجهاز`, h1: `اسأل<br>ملفات ${b("PDF")}<br>وملاحظاتك.`, sub: `إجابات من ملفاتك أنت، على جهاز ${b("Mac")}.` },
      "04_web": { eyebrow: "بحث في الويب · مع المصادر", h1: "يبحث في الويب<br><dim>عندما تكون<br>متصلًا.</dim>" },
      "05_memories": { eyebrow: "ذاكرة · على الجهاز", h1: "يتذكر.<br><dim>ويمكنك قراءة<br>كل ذكرى.</dim>" },
      "06_brains": { eyebrow: `${b("LLM")} محلي · نماذج على الجهاز`, h1: `اختر عقلك.<br><dim>يعمل على<br>جهازك ${b("Mac")}.</dim>`, sub: `ما يمكنك اختياره يعتمد على ذاكرة ${b("Mac")} لديك.` },
      "07_private": { eyebrow: "خصوصية بالتصميم", h1: "بلا حساب.<br>بلا تتبع.<br><dim>والإنترنت<br>باختيارك.</dim>", sub: `ملصق ${b("Apple")} لتطبيق ${b("M1K3")}: «لا تُجمع أي بيانات».` },
      "08_faces": { eyebrow: "وجوه ثلاثية الأبعاد · بدّلها متى شئت", h1: "اختر وجهًا.", tiles: ["الثعلب", "السحلية", "الحبّار", "الكولوبس"] },
      "09_sky": { eyebrow: "ذاكرة · على الجهاز", h1: "ذاكرتك،<br><dim>كأنها سماء.</dim>", sub: "كل نقطة ضوء شيء يتذكره." },
      "10_you-approve": { eyebrow: `سكربتات الوكيل · على جهاز ${b("Mac")} هذا`, h1: "يقترح.<br><dim>والقرار لك.</dim>", sub: "لا يعمل إلا ما وافقت عليه، بايتًا ببايت." },
    },
  },
};

module.exports = { L10N };
