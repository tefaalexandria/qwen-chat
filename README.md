# شات Qwen — Qwen Chat (Android)

تطبيق أندرويد خفيف للشات مع موديل **Qwen4-35B-A3B** عن طريق Gradio API بتاع الـ Space.
الفكرة الأساسية: الردود بتاخد دقيقة لحد خمس دقايق، فلازم الطلب يكمّل حتى لو الشاشة قفلت
أو المستخدم فتح تطبيق تاني. عشان كده الاتصال كله بيتم جوه **Foreground Service** بإشعار ثابت،
مش جوه الواجهة.

A lightweight Android chat app for a slow-answer LLM. The network call lives in a foreground
service so an answer keeps arriving while the screen is off or another app is in front.

## المميزات

- واجهة شات عربي RTL، وضع ليلي ونهاري (بيتبع النظام افتراضيًا، وفيه تبديل من القائمة).
- **قايمة محادثات** (من زرار ☰): كل محادثة محفوظة لوحدها على الجهاز، بعنوان بيتاخد من أول
  رسالة فيها. تقدر تفتح أي محادثة، تعيد تسميتها، أو تمسحها. المحادثة اللي فيها رد لسه جاي
  بتتعلم بـ«بيجهّز رد…» في القايمة.
- التحديث من نسخة ١.١.١ مايفقدش الشات القديم: بيتحوّل تلقائيًا لأول محادثة في القايمة.
- الرد بيوصل في الخلفية: إشعار ثابت طول ما فيه طلب شغال.
- المحادثة محفوظة محليًا (SharedPreferences) وبتفضل بعد إغلاق التطبيق.
- لو التطبيق اتقفل والطلب لسه شغال، بيرجع يكمّل من نفس الطلب بدل ما يبعته تاني.
- من غير أي مكتبات خارجية (لا AndroidX ولا Room ولا OkHttp) — APK حجمه صغير.
- من غير أي مفاتيح أو أسرار في الكود، ومن غير تتبع أو إعلانات.

## البنية

```
app/src/main/java/com/tefaalexandria/qwenchat/
  MainActivity.kt   واجهة الشات (مبنية بالكود، من غير XML layouts)
  ChatService.kt    foreground service: بيبعت الطلب ويستقبل الرد
  QwenClient.kt     عميل Gradio API (POST + SSE) — من غير أي اعتماد على أندرويد
  ChatStore.kt      تخزين المحادثة والطلب المعلّق في SharedPreferences
```

## بروتوكول المحادثة

1. `POST https://<space>/gradio_api/call/v2/chat` بجسم `{"message":"<النص>"}`
   (وفي حالة الفشل: `POST /gradio_api/call/chat` بجسم `{"data":["<النص>"]}`)
   → بيرجع `{"event_id":"..."}`
2. `GET https://<space>/gradio_api/call/chat/<event_id>` → stream من نوع SSE.
   السيرفر بيبعت `event: heartbeat` كل ١٥ ثانية، والرد بييجي في `event: complete`.
   مفيش read timeout؛ فيه بدل منه حارس صمت: لو السيرفر سكت ٥ دقايق الطلب بيتقفل بخطأ واضح.

## الذاكرة والسياق

الـAPI بتاع الـSpace بياخد باراميتر واحد بس (`message`) ومفيهوش `history`، فالتطبيق بيبني
الرسالة بنفسه: آخر ~٥٠٠٠ حرف من المحادثة (المستخدم / Qwen) + الرسالة الجديدة، والأقدم بيتقصّر
الأول. الرد بيرجع بسطر سرعة في آخره (`---` و`⚡ tokens/s`) والتطبيق بيشيله.


## مفتاح API (اختياري)

من القائمة ⋮ › «مفتاح API» تقدر تحط مفتاح Hugging Face بتاعك:

- المفتاح بيتخزن **مشفّر** على الجهاز: AES-GCM بمفتاح جوه Android Keystore (مش ممكن يتقرأ
  ولا يتصدّر)، والمخزّن في SharedPreferences هو البايتات المشفّرة بس.
- مفيش مفتاح في الكود ولا في الريبو ولا في أي لوج، والتطبيق بيبعته لهاجينج فيس بس.
- لما المفتاح موجود: `POST https://router.huggingface.co/v1/chat/completions` (متوافق مع OpenAI)
  والمحادثة بتتبعت كـ`messages` كاملة. الافتراضي `Qwen/Qwen2.5-72B-Instruct`، ولو مش متاح على
  الحساب بيجرّب `Qwen/Qwen3-32B`.
- لما مفيش مفتاح: التطبيق يرجع للـSpace العام (المحادثة بتتحوّل لنص واحد فيه آخر ~٥٠٠٠ حرف).

المفتاح لازم يكون عنده صلاحية **Make calls to Inference Providers** (توكن Fine-grained).
فيه زر «اختبر المفتاح» جوه نفس الشاشة بيبعت طلب صغير ويقول النتيجة أو سبب الرفض بالكود.
ولو الـrouter رفض الطلب، التطبيق بيكتب السبب في الشات ويكمّل تلقائيًا على الـSpace المجاني.

## البناء

محتاج Android SDK (build-tools 34، platform 34) و JDK 17 و Kotlin compiler.

```bash
ANDROID_SDK_ROOT=~/sdk JAVA_HOME=~/jdk17 ./build.sh
```

`build.sh` بيستخدم `aapt2` و`javac` و`kotlinc` و`d8` و`zipalign` و`apksigner` مباشرة،
من غير Gradle. لو حابب تفتح المشروع في Android Studio، فيه ملفات Gradle جاهزة في الجذر.

## الاختبارات

كل منطق القراءة والتخزين مكتوب من غير اعتماد على أندرويد، عشان يتجرّب على JVM عادي:

```bash
kotlinc app/src/main/java/com/tefaalexandria/qwenchat/QwenClient.kt \
        app/src/main/java/com/tefaalexandria/qwenchat/ChatStore.kt \
        app/src/main/java/com/tefaalexandria/qwenchat/Base64Codec.kt \
        app/src/main/java/com/tefaalexandria/qwenchat/HfClient.kt \
        tools/jvmtest/SseTest.kt -d /tmp/t.jar
java -cp "/tmp/t.jar:$HOME/kotlinc/lib/kotlin-stdlib.jar" SseTestKt
```

فيه اختبارات لقراءة الـSSE (٢١ حالة)، تخزين المحادثة، بناء نص السياق، مسار الـAPI،
كشف الرد المقطوع، والتعليمات الدائمة.

## التوقيع

الـ APK المنشور موقّع بمفتاح إصدار. المفتاح مش في الريبو (الريبو عام).
