package leasegate.bwgate;

/// The small scripts bwgate runs inside the Bitwarden extension through cdpg. `__VALUE__` is replaced
/// with a JSON-encoded string literal (Cdpg.jsStr) just before the script is sent. Single quotes
/// throughout, so the Java string needs no escaping.
final class BrowserJs {

    static final String
        STATE = "(async function(){var s=await chrome.storage.session.get(null);if(Object.keys(s).some(k=>k.indexOf('_crypto_userKey')>=0))return 'unlocked';var l=await chrome.storage.local.get('global_account_activeAccountId');return l.global_account_activeAccountId?'locked':'loggedout'})()",
        READY = "document.readyState+'|'+location.hash+'|'+(function(e){return e&&e.offsetParent!==null?1:0})(document.querySelector('input[type=password]'))+'|'+(function(e){return e&&e.offsetParent!==null?1:0})(document.querySelector('input[type=email]'))",
        FILL_PW = "(function(){var e=document.querySelector('input[type=password]');if(!e)return 'no-pw';var s=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set;s.call(e,__VALUE__);e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return 'ok'})()",
        FILL_EMAIL = "(function(){var e=document.querySelector('input[type=email]');if(!e)return 'no-email';var s=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set;s.call(e,__VALUE__);e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return 'ok'})()",
        CLICK = "(function(){var b=[].slice.call(document.querySelectorAll('button')).find(x=>x.innerText.trim()===__VALUE__);if(!b)return 'no-btn';b.click();return 'ok'})()";

    private BrowserJs() {}
}
