using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Globalization;
using System.IO;
using System.Text;
using System.Windows.Data;

namespace BatV2;

/// The window speaks English and Arabic from one table, the same keys the Android resources use.
public sealed class Loc : INotifyPropertyChanged
{
    public static Loc I { get; } = new Loc();

    static readonly Dictionary<string, string> En = new Dictionary<string, string>
    {
        ["home"] = "Home",
        ["app_name"] = "ÆNET",
        ["platform_name"] = "WINDOWS",
        ["ping_all_servers"] = "Ping all servers",
        ["open_navigation_drawer"] = "Open navigation drawer",
        ["connect"] = "Connect",
        ["disconnect"] = "Disconnect",
        ["status_disconnected"] = "Disconnected",
        ["status_connecting"] = "Connecting…",
        ["status_connected"] = "Connected",
        ["status_connected_no_response"] = "Connected (no response)",
        ["status_switching"] = "Switching server",
        ["no_server_selected"] = "No server selected",
        ["download"] = "DOWNLOAD",
        ["upload"] = "UPLOAD",
        ["duration"] = "DURATION",
        ["ping"] = "PING",
        ["servers"] = "SERVERS",
        ["filter_all"] = "All",
        ["filter_favorites"] = "Favorites",
        ["add_server"] = "Add server",
        ["subscriptions"] = "Subscriptions",
        ["subscriptions_desc"] = "Server lists that refresh themselves. Updating never interrupts a live connection.",
        ["add_subscription"] = "+ Add subscription",
        ["update_all"] = "Update all",
        ["diagnostics"] = "Diagnostics",
        ["run_diagnostics"] = "Run diagnostics",
        ["diag_dns"] = "DNS resolution",
        ["diag_tcp"] = "TCP connection",
        ["diag_tls"] = "TLS certificate",
        ["diag_proxy"] = "Through the proxy",
        ["settings"] = "Settings",
        ["settings_intro"] = "How ÆNET keeps the tunnel alive and treats certificates.",
        ["favorite"] = "Favorite",
        ["ping_server"] = "Ping",
        ["share_server"] = "Share",
        ["edit_server"] = "Edit",
        ["delete_server"] = "Delete",
        ["core_log"] = "Core log",
        ["about"] = "About",
        ["check_updates"] = "Check for updates",
        ["delete_all_servers"] = "Delete all servers",
        ["section_connection"] = "Connection",
        ["restart_automatically"] = "Restart automatically",
        ["restart_automatically_desc"] = "Restart the tunnel when it stops working",
        ["built_in"] = "Built in",
        ["minimize_to_tray"] = "Minimize to the tray",
        ["minimize_to_tray_desc"] = "Minimizing keeps ÆNET running next to the clock. Right-click the tray icon to exit.",
        ["system_proxy"] = "System proxy",
        ["proxy_on"] = "On",
        ["proxy_on_dead"] = "On, nothing listening",
        ["proxy_off"] = "Off",
        ["proxy_guard_on"] = "Guard installed: if ÆNET is killed or the power goes out, the proxy goes off by itself.",
        ["proxy_guard_off"] = "Guard not installed on this machine.",
        ["section_subscriptions"] = "SUBSCRIPTIONS",
        ["auto_update_subscriptions"] = "Auto-update subscriptions",
        ["auto_update_note"] = "Auto-update runs while ÆNET is open or its process is alive, for example while the VPN is connected. If Android stops the app, nothing updates in the background; due subscriptions update the next time you open ÆNET. A failed update keeps the old servers and never interrupts a live connection.",
        ["interval_off"] = "Off",
        ["interval_hour"] = "Every 1 hour",
        ["section_certificates"] = "Certificates",
        ["unverified_certificates"] = "Unverified certificates",
        ["unverified_certificates_desc"] = "Skip the certificate check for every TLS server, as requested by its link",
        ["always_on"] = "Always on",
        ["section_selected"] = "SELECTED SERVER",
        ["pin_certificates_automatically"] = "Pin certificates automatically",
        ["fragment_tls"] = "Fragment the TLS hello (helps against filtering)",
        ["pin_now"] = "Pin certificate now",
        ["section_app"] = "APP",
        ["section_language"] = "LANGUAGE",
        ["language_title"] = "App language",
        ["language_auto"] = "Auto (phone language)",
        ["language_arabic"] = "Arabic",
        ["language_english"] = "English",
        ["empty_server_list"] = "No servers here yet.\nTap + to bring one in.",
        ["empty_favorites_list"] = "No favorites yet.\nTap the star on a server to keep it here.",
        ["no_server_selected_add"] = "No server selected. Tap + to bring one in.",
        ["selected_server_label"] = "Selected: {0}",
        ["selected_server_connecting"] = "to {0}",
        ["via_line"] = "via {0} · {1} · {2}",
        ["choose_server"] = "No server selected. Choose one below.",
        ["checking"] = "Checking…",
        ["waiting"] = "Waiting",
        ["diag_no_server"] = "No server selected. Add one on the Servers tab first.",
        ["verdict_works_unverified"] = "Works, certificate unverified",
        ["verdict_all_good"] = "All good",
        ["verdict_needs_attention"] = "Needs attention",
        ["clipboard_empty"] = "Clipboard is empty",
        ["link_copied"] = "Link copied",
        ["cancel"] = "Cancel",
        ["close"] = "Close",
        ["save"] = "Save",
        ["never"] = "Never",
        ["import_added_count"] = "Added {0}",
        ["no_subscriptions_yet"] = "No subscriptions yet. Add one and its servers will keep themselves updated.",
        ["updating"] = "Updating…",
        ["update_now"] = "Update",
        ["add_subscription_title"] = "Add subscription",
        ["add_subscription_link_hint"] = "vless:// vmess:// trojan:// ss:// or a subscription link",
        ["delete_all_servers_message"] = "All {0} servers and their favorites will be removed. Subscriptions stay.",
        ["update_available"] = "ÆNET update available",
        ["current_version"] = "Current version: {0}",
        ["new_version"] = "New version: {0}",
        ["update_check_failed"] = "Update check failed: {0}",
        ["latest_version"] = "You’re using the latest version",
        ["about_details"] = "{0}\nCore: {1}\n\nTrojan, VLESS, VMess and Shadowsocks over the xray core.",
        ["server_fail"] = "fail",
        ["add_to_favorites"] = "Add to favorites",
        ["remove_from_favorites"] = "Remove from favorites",
        ["import_file"] = "Import file",
        ["import_file_desc"] = "Open a file that holds server links",
        ["paste_clipboard"] = "Paste from clipboard",
        ["paste_clipboard_desc"] = "Import a link you already copied",
        ["type_link"] = "Type a link",
        ["type_link_desc"] = "A server link, or a subscription link",
        ["new_empty_server"] = "New empty server",
        ["new_empty_server_desc"] = "Fill in the details yourself",
        ["add_subscription_option_desc"] = "A server list that keeps itself updated",
        ["delete_subscription"] = "Delete subscription",
        ["subscription_delete_message"] = "Its servers are removed too.",
        ["server_delete_title"] = "Delete \"{0}\"",
        ["share_server_warning"] = "Anyone who has this link or QR can use the server.",
        ["copy_link"] = "Copy link",
        ["send_server"] = "Send server",
        ["network_error"] = "network error",
        ["address_empty"] = "Address is empty",
        ["saved_next_connect"] = "Saved. Applies at the next connect",
        ["subscription_card_summary"] = "{0} · {1} servers\nLast updated: {2}{3}",
        ["summary_last_updated"] = "last updated {0}",
        ["not_updated_yet"] = "not updated yet",
        ["servers_count"] = "{0} servers",
        ["server_added"] = "Server added",
        ["server_exists"] = "This server already exists",
        ["certificate_pinned"] = "Certificate pinned. Reconnect to apply",
        ["saved_reconnect"] = "Saved. Reconnect to apply",
        ["exit_title"] = "Exit ÆNET",
        ["exit_connected"] = "The connection will stop.",
        ["exit_plain"] = "ÆNET will close.",
        ["yes"] = "Yes",
        ["no"] = "No",
        ["add_link_title"] = "Add link",
        ["add_link_desc"] = "Paste a vless, vmess, trojan or ss link, or a subscription link",
        ["add"] = "Add",
        ["subscription_added"] = "Subscription: {0} server(s)",
        ["subscription_running"] = "A subscription update is already running",
        ["no_subscriptions"] = "No subscriptions yet",
        ["updated_subs"] = "Updated {0} subscription(s)",
        ["update_check_failed_short"] = "Update check failed",
        ["up_to_date"] = "ÆNET is up to date",
        ["you_use_version"] = "You are using version {0}",
        ["about_title"] = "About ÆNET",
        ["log_title"] = "Core log",
        ["empty_log"] = "(empty. The log exists while the tunnel runs)",
        ["delete_server_title"] = "Delete server",
        ["delete_all_title"] = "Delete all",
        ["delete_all_ask"] = "Delete all servers?",
        ["language_note"] = "Arabic switches the window to right to left.",
        ["interval_hours_3"] = "Every 3 hours",
        ["interval_hours_4"] = "Every 4 hours",
        ["interval_hours_5"] = "Every 5 hours",
        ["interval_hours_6"] = "Every 6 hours",
        ["interval_hours_12"] = "Every 12 hours",
        ["interval_hours_24"] = "Every 24 hours",
        ["no_server_add"] = "No server selected. Click + to bring one in.",
        ["import_bad_link"] = "Copy a vless / vmess / trojan / ss link first then press +",
        ["add_subscription_desc"] = "Paste the subscription link",
        ["sub_invalid"] = "Subscription link is not valid",
        ["sub_too_large"] = "This subscription is too large",
        ["sub_empty"] = "No servers in this subscription",
        ["confirm_delete"] = "Delete \"{0}\"?",
        ["delete"] = "Delete",
        ["subs_off"] = "Automatic updates are off. Last updated: {0}.",
        ["subs_next"] = "Last updated: {0}. Next automatic update: {1}.",
        ["due_now"] = "due now",
        ["auto_update_prefix"] = "Auto update: {0}",
        ["time_today"] = "today {0}",
        ["time_tomorrow"] = "tomorrow {0}",
        ["diag_target"] = "Checking {0} · {1}:{2}",
        ["dns_ip"] = "IP address, no DNS needed",
        ["dns_timeout"] = "DNS did not answer in time",
        ["dns_ok"] = "{0} resolved to {1}",
        ["dns_empty"] = "No address found for this host",
        ["dns_fail"] = "DNS failed: {0}",
        ["tcp_fail"] = "Could not open a TCP connection",
        ["not_checked_unreachable"] = "Not checked, the server is unreachable",
        ["tcp_ok"] = "Reachable in {0} ms",
        ["tls_reality"] = "REALITY handshake, no certificate involved",
        ["tls_none"] = "No TLS, so there is no certificate to verify",
        ["tls_pinned_ok"] = "Matches the pinned certificate · valid until {0}",
        ["tls_pin_diff"] = "The presented certificate differs from the pinned one",
        ["tls_unverified"] = "Certificate could not be verified, the connection passes anyway by your setting",
        ["tls_ok"] = "Certificate verifies normally · valid until {0}",
        ["tls_fail"] = "TLS check did not complete: {0}",
        ["tunnel_connect_first"] = "Connect first to test through the proxy",
        ["tunnel_ok"] = "The live tunnel answers",
        ["tunnel_fail"] = "The live tunnel did not answer",
        ["verdict_no_server_title"] = "No server selected",
        ["verdict_no_server_body"] = "Pick a server in the Servers list, then run diagnostics again.",
        ["verdict_unreachable_title"] = "Server unreachable",
        ["verdict_unreachable_body"] = "The server did not answer. Pick another server, or update your subscriptions to get fresh ones.",
        ["verdict_tunnel_title"] = "Tunnel not answering",
        ["verdict_tunnel_body"] = "The server is reachable, but traffic through the live tunnel did not answer. ÆNET keeps retrying the same server.",
        ["verdict_unverified_body"] = "The server answers. The certificate could not be verified, and the connection passes anyway because that is how you set ÆNET up. Nothing was blocked.",
        ["verdict_good_proxy"] = "DNS, TCP, TLS and the proxy all answer normally.",
        ["verdict_good_no_proxy"] = "DNS, TCP and TLS answer normally. Connect to also test through the proxy.",
        ["verdict_failed_title"] = "Diagnostics failed",
        ["update_notes_missing"] = "No release notes were provided",
        ["update_prompt"] = "Version {0} is available\nCurrent version: {1}\n\n{2}\n\nDownload and verify the update?",
        ["download_action"] = "Download",
        ["later"] = "Later",
        ["update_verified_title"] = "Update verified",
        ["update_verified_body"] = "SHA-256 verification succeeded for {0}\n\nRun the installer now? ÆNET will close during installation",
        ["install_action"] = "Install",
        ["update_failed_title"] = "Update check failed",
        ["about_version"] = "Version {0}\n\nVLESS, VMess, Trojan and Shadowsocks over the Xray core.",
        ["pin_title"] = "Pin certificate",
        ["pin_action"] = "Pin it",
        ["pin_body"] = "Subject: {0}\nIssuer: {1}\nValid until: {2}\n\nPinning trusts THIS certificate only, even if expired. The app already does this by itself when the normal check fails. Use this to force it on a network you trust.",
    };

    static readonly Dictionary<string, string> Ar = new Dictionary<string, string>
    {
        ["home"] = "الرئيسية",
        ["app_name"] = "ÆNET",
        ["platform_name"] = "ويندوز",
        ["ping_all_servers"] = "اختبار كل السيرفرات",
        ["open_navigation_drawer"] = "فتح القائمة الجانبية",
        ["connect"] = "اتصال",
        ["disconnect"] = "قطع الاتصال",
        ["status_disconnected"] = "غير متصل",
        ["status_connecting"] = "جارٍ الاتصال…",
        ["status_connected"] = "متصل",
        ["status_connected_no_response"] = "متصل (مفيش استجابة)",
        ["status_switching"] = "جارٍ تبديل السيرفر",
        ["no_server_selected"] = "مفيش سيرفر متحدد",
        ["download"] = "التنزيل",
        ["upload"] = "الرفع",
        ["duration"] = "المدة",
        ["ping"] = "البينج",
        ["servers"] = "السيرفرات",
        ["filter_all"] = "الكل",
        ["filter_favorites"] = "المفضلة",
        ["add_server"] = "إضافة سيرفر",
        ["subscriptions"] = "الاشتراكات",
        ["subscriptions_desc"] = "قوائم سيرفرات بتتحدث تلقائيًا. التحديث مش بيقطع الاتصال.",
        ["add_subscription"] = "+ إضافة اشتراك",
        ["update_all"] = "تحديث الكل",
        ["diagnostics"] = "التشخيص",
        ["run_diagnostics"] = "تشغيل التشخيص",
        ["diag_dns"] = "فحص DNS",
        ["diag_tcp"] = "اتصال TCP",
        ["diag_tls"] = "شهادة TLS",
        ["diag_proxy"] = "من خلال البروكسي",
        ["settings"] = "الإعدادات",
        ["settings_intro"] = "إزاي ÆNET بيحافظ على النفق وبيتعامل مع الشهادات.",
        ["favorite"] = "المفضلة",
        ["ping_server"] = "اختبار الاتصال",
        ["share_server"] = "مشاركة",
        ["edit_server"] = "تعديل",
        ["delete_server"] = "حذف",
        ["core_log"] = "سجل النواة",
        ["about"] = "عن التطبيق",
        ["check_updates"] = "التحقق من التحديثات",
        ["delete_all_servers"] = "حذف كل السيرفرات",
        ["section_connection"] = "الاتصال",
        ["restart_automatically"] = "إعادة الاتصال تلقائيًا",
        ["restart_automatically_desc"] = "أعد تشغيل النفق لما الاتصال يقع",
        ["built_in"] = "مدمج",
        ["minimize_to_tray"] = "التصغير لشريط المهام",
        ["minimize_to_tray_desc"] = "التصغير بيخلي ÆNET شغال جانب الساعة. كليك يمين على الأيقونة للخروج.",
        ["system_proxy"] = "بروكسي النظام",
        ["proxy_on"] = "مفعّل",
        ["proxy_on_dead"] = "مفعّل ومفيش حاجة سامعة",
        ["proxy_off"] = "مقفول",
        ["proxy_guard_on"] = "الحارس متثبت: لو ÆNET اتقتل أو الكهربا قطعت، البروكسي بيقفل لوحده.",
        ["proxy_guard_off"] = "الحارس مش متثبت على الجهاز ده.",
        ["section_subscriptions"] = "الاشتراكات",
        ["auto_update_subscriptions"] = "تحديث الاشتراكات تلقائيًا",
        ["auto_update_note"] = "التحديث التلقائي بيشتغل طول ما ÆNET مفتوح أو عمليته شغالة، زي وقت اتصال الـVPN. لو Android وقف التطبيق، مش هيحصل تحديث في الخلفية؛ الاشتراكات اللي جه وقتها هتتحدث أول ما تفتح ÆNET. لو التحديث فشل، السيرفرات القديمة بتفضل ومش بيقطع اتصال شغال.",
        ["interval_off"] = "موقوف",
        ["interval_hour"] = "كل ساعة",
        ["section_certificates"] = "الشهادات",
        ["unverified_certificates"] = "شهادات غير موثقة",
        ["unverified_certificates_desc"] = "تخطى التحقق من شهادة كل سيرفر TLS، زي ما الرابط طلب",
        ["always_on"] = "دائمًا مفعّل",
        ["section_selected"] = "السيرفر المختار",
        ["pin_certificates_automatically"] = "تثبيت الشهادات تلقائيًا",
        ["fragment_tls"] = "تقسيم TLS hello (بيساعد ضد الفلترة)",
        ["pin_now"] = "تثبيت الشهادة دلوقتي",
        ["section_app"] = "التطبيق",
        ["section_language"] = "اللغة",
        ["language_title"] = "لغة التطبيق",
        ["language_auto"] = "تلقائي (لغة التليفون)",
        ["language_arabic"] = "العربية",
        ["language_english"] = "الإنجليزية",
        ["empty_server_list"] = "مفيش سيرفرات هنا لسه.\nاضغط + لإضافة سيرفر.",
        ["empty_favorites_list"] = "مفيش مفضلة لسه.\nاضغط النجمة على سيرفر عشان تضيفه هنا.",
        ["no_server_selected_add"] = "مفيش سيرفر محدد. اضغط + لإضافة سيرفر.",
        ["selected_server_label"] = "المحدد: {0}",
        ["selected_server_connecting"] = "جارٍ الاتصال بـ {0}",
        ["via_line"] = "عن طريق {0} · {1} · {2}",
        ["choose_server"] = "مفيش سيرفر محدد. اختار واحد من تحت.",
        ["checking"] = "جاري الفحص…",
        ["waiting"] = "في انتظار الفحص",
        ["diag_no_server"] = "مفيش سيرفر محدد. أضف سيرفر من تبويب السيرفرات الأول.",
        ["verdict_works_unverified"] = "الاتصال شغال، الشهادة غير موثقة",
        ["verdict_all_good"] = "كله تمام",
        ["verdict_needs_attention"] = "محتاج مراجعة",
        ["clipboard_empty"] = "الحافظة فاضية",
        ["link_copied"] = "تم نسخ الرابط",
        ["cancel"] = "إلغاء",
        ["close"] = "إغلاق",
        ["save"] = "حفظ",
        ["never"] = "أبدًا",
        ["import_added_count"] = "تمت إضافة {0}",
        ["no_subscriptions_yet"] = "مفيش اشتراكات لسه. ضيف واحد وسيرفراته هتتحدث لوحدها.",
        ["updating"] = "جاري التحديث…",
        ["update_now"] = "تحديث",
        ["add_subscription_title"] = "إضافة اشتراك",
        ["add_subscription_link_hint"] = "vless:// vmess:// trojan:// ss:// أو رابط اشتراك",
        ["delete_all_servers_message"] = "هيتم حذف كل السيرفرات وعددها {0} والمفضلة. الاشتراكات هتفضل.",
        ["update_available"] = "في تحديث جديد لـÆNET",
        ["current_version"] = "الإصدار الحالي: {0}",
        ["new_version"] = "الإصدار الجديد: {0}",
        ["update_check_failed"] = "فشل التحقق من التحديث: {0}",
        ["latest_version"] = "أنت على أحدث إصدار",
        ["about_details"] = "{0}\nالنواة: {1}\n\nTrojan وVLESS وVMess وShadowsocks من خلال نواة xray.",
        ["server_fail"] = "فشل",
        ["add_to_favorites"] = "إضافة للمفضلة",
        ["remove_from_favorites"] = "إزالة من المفضلة",
        ["import_file"] = "استيراد ملف",
        ["import_file_desc"] = "افتح ملف فيه روابط السيرفرات",
        ["paste_clipboard"] = "لصق من الحافظة",
        ["paste_clipboard_desc"] = "استيراد رابط نسخته قبل كده",
        ["type_link"] = "كتابة رابط",
        ["type_link_desc"] = "رابط سيرفر أو رابط اشتراك",
        ["new_empty_server"] = "سيرفر جديد فاضي",
        ["new_empty_server_desc"] = "اكتب التفاصيل بنفسك",
        ["add_subscription_option_desc"] = "قائمة سيرفرات بتحدث نفسها تلقائيًا",
        ["delete_subscription"] = "حذف الاشتراك",
        ["subscription_delete_message"] = "سيرفراته هتتحذف كمان.",
        ["server_delete_title"] = "حذف \"{0}\"",
        ["share_server_warning"] = "أي حد معاه الرابط أو رمز QR يقدر يستخدم السيرفر.",
        ["copy_link"] = "نسخ الرابط",
        ["send_server"] = "إرسال السيرفر",
        ["network_error"] = "خطأ في الشبكة",
        ["address_empty"] = "العنوان فاضي",
        ["saved_next_connect"] = "اتحفظ. بيتطبق مع الاتصال الجاي",
        ["subscription_card_summary"] = "{0} · {1} سيرفر\nآخر تحديث: {2}{3}",
        ["summary_last_updated"] = "آخر تحديث {0}",
        ["not_updated_yet"] = "لسه ما اتحدثش",
        ["servers_count"] = "{0} سيرفر",
        ["server_added"] = "تمت إضافة السيرفر",
        ["server_exists"] = "السيرفر ده موجود بالفعل",
        ["certificate_pinned"] = "تم تثبيت الشهادة. أعد الاتصال للتطبيق",
        ["saved_reconnect"] = "تم الحفظ. أعد الاتصال للتطبيق",
        ["exit_title"] = "الخروج من ÆNET",
        ["exit_connected"] = "الاتصال هيتوقف.",
        ["exit_plain"] = "ÆNET هيتقفل.",
        ["yes"] = "نعم",
        ["no"] = "لا",
        ["add_link_title"] = "إضافة رابط",
        ["add_link_desc"] = "الصق رابط vless أو vmess أو trojan أو ss، أو رابط اشتراك",
        ["add"] = "إضافة",
        ["subscription_added"] = "الاشتراك: {0} سيرفر",
        ["subscription_running"] = "فيه تحديث اشتراك شغال بالفعل",
        ["no_subscriptions"] = "مفيش اشتراكات لسه",
        ["updated_subs"] = "تم تحديث {0} اشتراك",
        ["update_check_failed_short"] = "فشل فحص التحديثات",
        ["up_to_date"] = "ÆNET محدث لآخر إصدار",
        ["you_use_version"] = "إنت بتستخدم الإصدار {0}",
        ["about_title"] = "عن ÆNET",
        ["log_title"] = "سجل النواة",
        ["empty_log"] = "(فاضي. السجل بيتكتب وقت تشغيل النفق)",
        ["delete_server_title"] = "حذف السيرفر",
        ["delete_all_title"] = "حذف الكل",
        ["delete_all_ask"] = "تحذف كل السيرفرات؟",
        ["language_note"] = "العربي بيحوّل النافذة من اليمين للشمال.",
        ["interval_hours_3"] = "كل 3 ساعة",
        ["interval_hours_4"] = "كل 4 ساعة",
        ["interval_hours_5"] = "كل 5 ساعة",
        ["interval_hours_6"] = "كل 6 ساعة",
        ["interval_hours_12"] = "كل 12 ساعة",
        ["interval_hours_24"] = "كل 24 ساعة",
        ["no_server_add"] = "مفيش سيرفر محدد. اضغط + لإضافة سيرفر.",
        ["import_bad_link"] = "انسخ رابط vless أو vmess أو trojan أو ss الأول وبعدين اضغط +",
        ["add_subscription_desc"] = "الصق رابط الاشتراك",
        ["sub_invalid"] = "رابط الاشتراك مش صحيح",
        ["sub_too_large"] = "الاشتراك ده كبير أوي",
        ["sub_empty"] = "مفيش سيرفرات في الاشتراك ده",
        ["confirm_delete"] = "تحذف \"{0}\"؟",
        ["delete"] = "حذف",
        ["subs_off"] = "التحديث التلقائي مقفول. آخر تحديث: {0}.",
        ["subs_next"] = "آخر تحديث: {0}. التحديث التلقائي الجاي: {1}.",
        ["due_now"] = "مستحق دلوقتي",
        ["auto_update_prefix"] = "التحديث التلقائي: {0}",
        ["time_today"] = "النهاردة {0}",
        ["time_tomorrow"] = "بكرة {0}",
        ["diag_target"] = "فحص {0} · {1}:{2}",
        ["dns_ip"] = "عنوان IP، مش محتاج DNS",
        ["dns_timeout"] = "DNS مردش في الوقت",
        ["dns_ok"] = "{0} اتحول لـ {1}",
        ["dns_empty"] = "مفيش عنوان للاسم ده",
        ["dns_fail"] = "فشل DNS: {0}",
        ["tcp_fail"] = "مش قادر يفتح اتصال TCP",
        ["not_checked_unreachable"] = "ما اتفحصش، السيرفر مش متاح",
        ["tcp_ok"] = "متاح في {0} مللي",
        ["tls_reality"] = "مصافحة REALITY، مفيش شهادة هنا",
        ["tls_none"] = "مفيش TLS، فمفيش شهادة تتأكد",
        ["tls_pinned_ok"] = "مطابق للشهادة المثبتة · صالحة لحد {0}",
        ["tls_pin_diff"] = "الشهادة المقدمة مختلفة عن المثبتة",
        ["tls_unverified"] = "الشهادة مش موثقة، والاتصال بيمر عادي حسب إعدادك",
        ["tls_ok"] = "الشهادة موثقة · صالحة لحد {0}",
        ["tls_fail"] = "فحص TLS ما كملش: {0}",
        ["tunnel_connect_first"] = "اتصل الأول عشان تختبر من خلال البروكسي",
        ["tunnel_ok"] = "النفق شغال وبيرد",
        ["tunnel_fail"] = "النفق مردش",
        ["verdict_no_server_title"] = "مفيش سيرفر محدد",
        ["verdict_no_server_body"] = "اختار سيرفر من قائمة السيرفرات وبعدين شغّل الفحص تاني.",
        ["verdict_unreachable_title"] = "السيرفر مش متاح",
        ["verdict_unreachable_body"] = "السيرفر مردش. اختار سيرفر تاني، أو حدّث اشتراكاتك عشان تجيب سيرفرات جديدة.",
        ["verdict_tunnel_title"] = "النفق مش بيرد",
        ["verdict_tunnel_body"] = "السيرفر متاح، بس الترافيك من خلال النفق مردش. ÆNET بيفضل يعيد المحاولة على نفس السيرفر.",
        ["verdict_unverified_body"] = "السيرفر بيرد. الشهادة مش موثقة، والاتصال بيمر عادي لأن ده إعدادك في ÆNET. مفيش حاجة اتقفلت.",
        ["verdict_good_proxy"] = "DNS وTCP وTLS والبروكسي كلهم شغالين طبيعي.",
        ["verdict_good_no_proxy"] = "DNS وTCP وTLS شغالين طبيعي. اتصل عشان تختبر البروكسي كمان.",
        ["verdict_failed_title"] = "الفحص فشل",
        ["update_notes_missing"] = "مفيش ملاحظات إصدار",
        ["update_prompt"] = "الإصدار {0} متاح\nإصدارك الحالي: {1}\n\n{2}\n\nتنزيل التحديث والتحقق منه؟",
        ["download_action"] = "تنزيل",
        ["later"] = "بعدين",
        ["update_verified_title"] = "التحديث اتأكد",
        ["update_verified_body"] = "تم التحقق من SHA-256 لـ {0}\n\nتشغّل المثبّت دلوقتي؟ ÆNET هيقفل وقت التثبيت",
        ["install_action"] = "تثبيت",
        ["update_failed_title"] = "فشل فحص التحديثات",
        ["about_version"] = "الإصدار {0}\n\nVLESS وVMess وTrojan وShadowsocks عبر نواة Xray.",
        ["pin_title"] = "تثبيت الشهادة",
        ["pin_action"] = "ثبّتها",
        ["pin_body"] = "الموضوع: {0}\nالمصدر: {1}\nصالحة لحد: {2}\n\nالتثبيت بيثق في الشهادة دي بس، حتى لو منتهية. التطبيق بيعمل كده لوحده لما الفحص العادي يفشل. استخدمه عشان تفرضه على شبكة واثق فيها.",
    };
    public event PropertyChangedEventHandler PropertyChanged;
    public event Action Changed;

    string choice = "auto";

    Loc()
    {
        try
        {
            var path = Path.Combine(Store.Dir, "language.txt");
            if (File.Exists(path)) choice = File.ReadAllText(path).Trim();
        }
        catch { }
        if (choice != "ar" && choice != "en") choice = "auto";
    }

    /// the saved choice: auto, en or ar
    public string Choice => choice;

    /// the language actually on screen
    public static string Resolved => I.choice != "auto"
        ? I.choice
        : CultureInfo.CurrentUICulture.TwoLetterISOLanguageName == "ar" ? "ar" : "en";

    public static bool IsRtl => Resolved == "ar";

    public string this[string key]
    {
        get
        {
            var table = IsRtl ? Ar : En;
            return key != null && table.TryGetValue(key, out var value) ? value : key;
        }
    }

    public static string F(string key, params object[] args) =>
        args == null || args.Length == 0
            ? I[key]
            : string.Format(CultureInfo.InvariantCulture, I[key], args);

    public void SetChoice(string value)
    {
        if (value != "ar" && value != "en") value = "auto";
        if (value == choice) return;
        choice = value;
        try { File.WriteAllText(Path.Combine(Store.Dir, "language.txt"), choice); } catch { }
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs("Item[]"));
        Changed?.Invoke();
    }

    /// Archivo for Latin and numbers, Almarai for Arabic, like the two font sets on Android
    public static System.Windows.Media.FontFamily BodyFont => Family(IsRtl ? "Arabic" : "Body", IsRtl ? "Almarai" : "Archivo SemiBold");

    public static System.Windows.Media.FontFamily DisplayFont => Family(IsRtl ? "Arabic" : "Display", IsRtl ? "Almarai" : "Archivo SemiBold");

    static System.Windows.Media.FontFamily Family(string folder, string name)
    {
        try { return new System.Windows.Media.FontFamily(new Uri("pack://application:,,,/"), "./Fonts/" + folder + "/#" + name); }
        catch { return new System.Windows.Media.FontFamily("Segoe UI"); }
    }
}

/// Letter spacing, the one thing WPF has no property for: a thin space between letters, the way
/// Android's letterSpacing looks. Arabic is left alone, because a space between joined letters
/// breaks the word.
public sealed class Track : IValueConverter
{
    readonly double ratio;

    Track(double ratio) { this.ratio = ratio; }

    public static readonly IValueConverter Wide = new Track(0.16);
    public static readonly IValueConverter Wider = new Track(0.18);
    public static readonly IValueConverter Tight = new Track(0.08);

    public object Convert(object value, Type targetType, object parameter, CultureInfo culture)
    {
        if (value is not string text || text.Length < 2 || Loc.IsRtl) return value;
        var space = ratio >= 0.15 ? "\u2009" : "\u200A";
        var sb = new StringBuilder(text.Length * 2);
        for (int i = 0; i < text.Length; i++)
        {
            sb.Append(text[i]);
            if (i < text.Length - 1 && text[i] != ' ') sb.Append(space);
        }
        return sb.ToString();
    }

    public object ConvertBack(object value, Type targetType, object parameter, CultureInfo culture) =>
        throw new NotSupportedException();
}
