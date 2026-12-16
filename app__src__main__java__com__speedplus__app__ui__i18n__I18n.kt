package com.speedplus.app.ui.i18n

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import com.speedplus.app.ui.theme.AppPrefs

private val table: Map<String, String> = mapOf(
        "Test server" to "টেস্ট সার্ভার",
        "Blank = Cloudflare" to "খালি = Cloudflare",
        "Save" to "সেভ",
        "Saved." to "সেভ হয়েছে।",
        "Server did not answer. Not saved." to "সার্ভার উত্তর দেয়নি। সেভ হয়নি।",
        "Home" to "হোম",
        "Speed" to "স্পিড",
        "Modes" to "মোড",
        "Settings" to "সেটিংস",
        "Language" to "ভাষা",
        "Theme color" to "থিমের রঙ",
        "History" to "হিস্ট্রি",
        "DOWNLOAD" to "ডাউনলোড",
        "UPLOAD" to "আপলোড",
        "LATENCY" to "লেটেন্সি",
        "JITTER" to "জিটার",
        "QUALITY" to "কোয়ালিটি",
        "Excellent" to "চমৎকার",
        "Good" to "ভালো",
        "Fair" to "মোটামুটি",
        "Poor" to "খারাপ",
        "Unstable" to "অস্থির",
        "Optimize" to "অপটিমাইজ",
        "Details" to "বিস্তারিত",
        "Hide" to "লুকান",
        "Cancel" to "বাতিল",
        "Close" to "বন্ধ",
        "Back" to "পেছনে",
        "Stop" to "থামান",
        "Start" to "শুরু",
        "Done" to "শেষ",
        "Delete" to "মুছুন",
        "Undo" to "আগের অবস্থায় ফেরা",
        "Before" to "আগে",
        "After" to "পরে",
        "Better" to "ভালো",
        "Worse" to "খারাপ",
        "Same" to "একই",
        "None" to "কিছু না",
        "Off" to "বন্ধ",
        "Automatic" to "অটোমেটিক",
        "Time" to "সময়",
        "Readings" to "রিডিং",
        "Median" to "মাঝারি মান",
        "Jitter" to "জিটার",
        "Latency (median)" to "লেটেন্সি (মাঝারি)",
        "Download" to "ডাউনলোড",
        "Upload" to "আপলোড",
        "Gaming" to "গেমিং",
        "Streaming" to "স্ট্রিমিং",
        "Idle" to "অলস অবস্থায়",
        "Protocol" to "প্রোটোকল",
        "Connection" to "কানেকশন",
        "Data type" to "ডেটার ধরন",
        "Metered" to "সীমিত ডেটা",
        "Unmetered" to "আনলিমিটেড",
        "Mobile data" to "মোবাইল ডেটা",
        "Offline" to "অফলাইন",
        "No connection" to "কানেকশন নেই",
        "No answer" to "উত্তর নেই",
        "Not measured" to "মাপা হয়নি",
        "not tested" to "টেস্ট হয়নি",
        "Not reported" to "জানা যায়নি",
        "Failed requests" to "ব্যর্থ রিকোয়েস্ট",
        "DNS lookup" to "DNS খোঁজার সময়",
        "Extra delay under load" to "চাপের সময় বাড়তি দেরি",
        "Measure latency" to "লেটেন্সি মাপুন",
        "Measuring... tap to cancel" to "মাপা হচ্ছে... বাতিল করতে চাপুন",
        "Measuring..." to "মাপা হচ্ছে...",
        "Measuring" to "মাপা হচ্ছে",
        "Checking again" to "আবার যাচাই হচ্ছে",
        "Checking connection..." to "কানেকশন দেখা হচ্ছে...",
        "Test DNS" to "DNS টেস্ট",
        "Test again" to "আবার টেস্ট",
        "Start test" to "টেস্ট শুরু",
        "Cancel test" to "টেস্ট বাতিল",
        "Test complete." to "টেস্ট শেষ।",
        "Try again" to "আবার চেষ্টা",
        "Start over" to "নতুন করে শুরু",
        "Speed Lab" to "স্পিড ল্যাব",
        "DNS Intelligence" to "DNS বিশ্লেষণ",
        "CURRENT DNS" to "বর্তমান DNS",
        "Network DNS" to "নেটওয়ার্কের DNS",
        "Private DNS" to "প্রাইভেট DNS",
        "Open network settings" to "নেটওয়ার্ক সেটিংস খুলুন",
        "Copy hostname" to "হোস্টনেম কপি",
        "Game type" to "গেমের ধরন",
        "Start live check" to "লাইভ চেক শুরু",
        "Start again" to "আবার শুরু",
        "Video quality" to "ভিডিও কোয়ালিটি",
        "Start streaming test" to "স্ট্রিমিং টেস্ট শুরু",
        "Average speed" to "গড় স্পিড",
        "Lowest second" to "সবচেয়ে কম স্পিড",
        "Data used" to "খরচ হওয়া ডেটা",
        "Include speed test" to "স্পিড টেস্টসহ",
        "Without speed test" to "স্পিড টেস্ট ছাড়া",
        "What this does" to "এটা কী করে",
        "Suggested change" to "প্রস্তাবিত পরিবর্তন",
        "How to apply it" to "কীভাবে করবেন",
        "What the numbers show" to "ফলাফল কী বলছে",
        "Save results on this phone" to "ফলাফল ফোনে রাখুন",
        "View history" to "হিস্ট্রি দেখুন",
        "Delete all history" to "সব হিস্ট্রি মুছুন",
        "Delete all history?" to "সব হিস্ট্রি মুছবেন?",
        "Privacy" to "গোপনীয়তা",
        "Use mobile data?" to "মোবাইল ডেটা ব্যবহার করবেন?",
        "Low" to "কম",
        "Moderate" to "মাঝারি",
        "High" to "বেশি",
        "Light" to "হালকা",
        "Standard" to "সাধারণ",
        "Thorough" to "বিস্তারিত",
        "The live chart~" to "প্রথম টেস্টের পর এখানে চার্ট দেখাবে",
        "Measures first~" to "আগে মাপে, সংখ্যা অনুযায়ী পরামর্শ দেয়, পরে আবার যাচাই করে",
        "Uses about 11~" to "খুব অল্প ডেটা লাগে (কয়েক KB)।",
        "Compares Cloudflare~" to "আপনার DNS-এর সাথে Cloudflare, Google, Quad9 তুলনা করে।",
        "About 40 tiny~" to "১০০ KB-এর কম ডেটা লাগে। DNS স্পিড আর ডাউনলোড স্পিড এক নয়; এটা শুধু কানেকশন শুরু হওয়ার গতি।",
        "Android does not let apps change this~" to "অ্যাপ এটা বদলাতে পারে না। ফেরত যেতে Private DNS আবার Automatic বা Off করুন।",
        "To use it:~" to "ব্যবহার করতে: নেটওয়ার্ক সেটিংসে Private DNS খুলে \"Private DNS provider hostname\" বেছে এটা লিখুন:",
        "A VPN is active. It~" to "VPN চালু আছে, তাই ফলাফল ভিন্ন হতে পারে।",
        "Real measurements of~" to "গেম আর ভিডিওর জন্য আপনার লাইন কতটা স্থির তা মাপে।",
        "Latency is measured to~" to "এটা Cloudflare পর্যন্ত মাপা, গেম সার্ভার পর্যন্ত নয়। অ্যাপ আপনার পিং কমাতে পারে না। ২ মিনিটে নিজে থেমে যায়।",
        "The pauses are~" to "বিরতিগুলো মাপা স্পিড থেকে করা অনুমান। ভিডিও সার্ভার ধীর হলে ফোন থেকে ঠিক করা যায় না।",
        "The speed test uses up to 40~" to "স্পিড টেস্টে আগে ও পরে ৪০ MB করে (মোট ৮০ MB) লাগতে পারে।",
        "1. Measures your~" to "১. কানেকশন মাপে\n২. আসল সমস্যা খোঁজে\n৩. প্রমাণ থাকলেই পরামর্শ দেয়\n৪. পরিবর্তন আপনি করবেন\n৫. আবার মেপে আগে-পরে দেখায়",
        "Nothing is changed auto~" to "নিজে থেকে কিছু বদলায় না।",
        "The full run~" to "প্রায় এক মিনিট লাগে, দুবার ৪০ MB পর্যন্ত।",
        "Connect to the internet~" to "শুরু করতে ইন্টারনেট চালু করুন।",
        "Keep the app open~" to "অ্যাপ খোলা রাখুন, নেটওয়ার্ক বদলাবেন না।",
        "No setting that~" to "বদলানোর মতো কিছু পাওয়া যায়নি।",
        "1. Tap~" to "১. \"Copy hostname\" চাপুন\n২. নেটওয়ার্ক সেটিংসে Private DNS খুলুন\n৩. \"Private DNS provider hostname\" বেছে পেস্ট করুন:",
        "4. Save~" to "৪. সেভ করে ফিরে এসে \"যাচাই\" চাপুন।",
        "Verify (run~" to "যাচাই করুন",
        "I will not change~" to "কিছু বদলাব না",
        "Android now reports~" to "নতুন Private DNS চালু হয়েছে; এটা আগে-পরের তুলনা।",
        "Android does not report~" to "প্রস্তাবিত DNS চালু হয়নি; পার্থক্য স্বাভাবিক ওঠানামা।",
        "Small differences~" to "ছোট পার্থক্য ধরা হয় না; স্পিড স্বাভাবিকভাবেই ওঠানামা করে।",
        "Only the summary~" to "শুধু টেস্টের সারাংশ রাখে, কোথাও পাঠায় না।",
        "Android does not let apps change Private~" to "অ্যাপ Private DNS বদলাতে পারে না; নিজে সেটিংস থেকে করুন।",
        "VPN and Cloudflare WARP" to "VPN ও Cloudflare WARP",
        "This app has no VPN~" to "এই অ্যাপে VPN নেই। একসাথে একটাই VPN চলে। WARP সবসময় স্পিড বাড়ায় না।",
        "Official Cloudflare~" to "অফিশিয়াল WARP পেজ",
        "Internet permission~" to "ইন্টারনেট অনুমতি: টেস্টের জন্য। নেটওয়ার্ক অনুমতি: Wi-Fi না মোবাইল ডেটা জানতে। কোনো অ্যাকাউন্ট, ট্র্যাকিং বা বিজ্ঞাপন নেই।",
        "This removes every~" to "ফোনের সব সেভ করা ফলাফল মুছে যাবে।",
        "Nothing saved yet~" to "এখনো কিছু সেভ হয়নি।",
        "Measures real download~" to "আসল ডাউনলোড ও আপলোড স্পিড আর লাইনের স্থিরতা মাপে।",
        "Tested against~" to "Cloudflare সার্ভারে টেস্ট করা। আসল অ্যাপে স্পিড কম-বেশি হতে পারে।",
        "Checking latency on~" to "লেটেন্সি দেখা হচ্ছে...",
        "Testing download..." to "ডাউনলোড টেস্ট হচ্ছে...",
        "Testing upload..." to "আপলোড টেস্ট হচ্ছে...",
        "Latency stays steady~" to "লাইন ব্যস্ত থাকলেও লেটেন্সি স্থির।",
        "Latency rises~" to "লাইন ব্যস্ত হলে লেটেন্সি বাড়ে।",
        "Latency jumps~" to "লাইন ব্যস্ত হলে লেটেন্সি অনেক বাড়ে; গেম ও কলে ল্যাগ হতে পারে।",
        "No internet connection to test." to "ইন্টারনেট কানেকশন নেই।",
        "The network changed~" to "নেটওয়ার্ক বদলে গেছে, তাই ফলাফল বাতিল।",
        "No answer from the test~" to "টেস্ট সার্ভার উত্তর দেয়নি। আবার চেষ্টা করুন।",
        "The speed test failed~" to "স্পিড টেস্ট ব্যর্থ। আবার চেষ্টা করুন।",
        "The test failed~" to "টেস্ট ব্যর্থ। আবার চেষ্টা করুন।",
        "Good for this game type" to "এই গেমের জন্য ভালো",
        "Playable, expect some lag" to "খেলা যাবে, কিছু ল্যাগ হবে",
        "Likely to lag" to "ল্যাগ হতে পারে",
        "Collecting data" to "ডেটা সংগ্রহ হচ্ছে",
        "Low buffering risk" to "বাফারিং ঝুঁকি কম",
        "Some buffering risk" to "কিছু বাফারিং ঝুঁকি",
        "High buffering risk" to "বাফারিং ঝুঁকি বেশি",
        "Your current DNS is fine" to "আপনার বর্তমান DNS ঠিক আছে",
        "Your current DNS answered~" to "বর্তমান DNS আর সেরা বিকল্পের পার্থক্য নিচের সংখ্যায় দেখুন। DNS ডাউনলোড স্পিড বাড়ায় না।",
        "* looks faster for you" to "আপনার জন্য * দ্রুততর",
        "High latency" to "লেটেন্সি বেশি",
        "Latency is unstable" to "লেটেন্সি অস্থির",
        "A VPN is active" to "VPN চালু আছে",
        "Nothing wrong found~" to "মাপা তথ্যে কোনো সমস্যা নেই",
        "Measurably better" to "স্পষ্ট উন্নতি",
        "Measurably worse" to "স্পষ্ট অবনতি",
        "No measurable change" to "কোনো পরিবর্তন নেই",
        "Testing * (* of *)..." to "* টেস্ট হচ্ছে (*/*)...",
        "Uses up to * MB. Takes about * seconds." to "সর্বোচ্চ * MB, প্রায় * সেকেন্ড।",
        "This test can use up to *" to "এই টেস্টে ডেটা খরচ হতে পারে: *",
        "Needs roughly * Mbps, steadily." to "টানা প্রায় * Mbps দরকার।",
        "Bufferbloat: *" to "বাফারব্লোট: *",
        "* · Internet verified" to "* · ইন্টারনেট আছে",
        "* · Internet not verified" to "* · ইন্টারনেট নিশ্চিত নয়"
)

private val prefixes = table.filterKeys { it.endsWith("~") }
    .map { it.key.dropLast(1) to it.value }
    .sortedByDescending { it.first.length }

private val patterns = table.filterKeys { "*" in it }.map { (key, value) ->
    Regex(key.split("*").joinToString("(.+?)") { Regex.escape(it) }) to value
}

fun translate(text: String): String {
    table[text]?.let { return it }
    prefixes.firstOrNull { text.startsWith(it.first) }?.let { return it.second }
    if ('\n' in text) return text.split('\n').joinToString("\n") { translate(it) }
    for ((regex, value) in patterns) {
        val match = regex.matchEntire(text) ?: continue
        val parts = value.split("*")
        return buildString {
            parts.forEachIndexed { i, part ->
                append(part)
                if (i < parts.lastIndex) append(translate(match.groupValues.getOrElse(i + 1) { "" }))
            }
        }
    }
    return text
}

/** Same as Material Text, but shows Bangla when that language is chosen. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    style: TextStyle = LocalTextStyle.current
) {
    androidx.compose.material3.Text(
        text = if (AppPrefs.bangla) translate(text) else text,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        textAlign = textAlign,
        maxLines = maxLines,
        style = style
    )
}
