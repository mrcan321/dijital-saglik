#!/usr/bin/env bash
# Google Play'e yükleme yetkisinin Google Cloud tarafını kurar. Play Console'daki hesapla, tarayıcıdaki
# Google Cloud Shell'de bir kez çalıştırılır: https://shell.cloud.google.com
#
# Şifre veya anahtar dosyası üretmez. Google yalnızca bu deponun main dalında çalışan GitHub derlemesini
# tanır ve ona kısa ömürlü bir izin verir. Yarıda kalırsa yeniden çalıştırılabilir. Kart gerekmez.
#
# Kullanım: ./araclar/play-erisim.sh [proje-kimliği]
set -euo pipefail

DEPO=mrcan321/dijital-saglik
# Depo silinir ve adını başkası alırsa yetki ona geçmesin diye ad yerine numaraya bakılır.
DEPO_NO=1506234905
HESAP=github-yukleme
HAVUZ=github
SAGLAYICI=depo

command -v gcloud >/dev/null || { echo "gcloud yok. Bu betiği https://shell.cloud.google.com içinde çalıştır." >&2; exit 1; }
g() { gcloud --quiet "$@"; }
# Yeni açılan kaynak Google'ın her yerinde hemen görünmeyebilir.
dene() {
    local kez
    for kez in 1 2 3 4 5 6; do
        "$@" && return
        [[ $kez == 6 ]] || { echo "Olmadı, birazdan yeniden denenecek..." >&2; sleep "${BEKLEME:-10}"; }
    done
    return 1
}

proje=${1:-$(g projects list --filter='projectId:play-yukleme-*' --format='value(projectId)' --limit=1)}
if [[ -n $proje ]] && g projects describe "$proje" --format='value(projectId)' >/dev/null 2>&1; then
    echo "Proje var: $proje"
else
    proje=${proje:-play-yukleme-$(od -An -N3 -tx1 /dev/urandom | tr -d ' \n')}
    echo "Proje açılıyor: $proje"
    g projects create "$proje" --name="Play yukleme" || {
        echo "Proje açılamadı. https://console.cloud.google.com adresinde şartları kabul edip komutu yeniden çalıştır." >&2
        exit 1
    }
fi

echo "Google Play ve kimlik servisleri açılıyor..."
dene g services enable androidpublisher.googleapis.com iam.googleapis.com iamcredentials.googleapis.com \
    sts.googleapis.com --project="$proje"

eposta=$HESAP@$proje.iam.gserviceaccount.com
g iam service-accounts describe "$eposta" --project="$proje" >/dev/null 2>&1 ||
    dene g iam service-accounts create "$HESAP" --project="$proje" --display-name="GitHub yukleme"

g iam workload-identity-pools describe "$HAVUZ" --project="$proje" --location=global >/dev/null 2>&1 ||
    dene g iam workload-identity-pools create "$HAVUZ" --project="$proje" --location=global --display-name="GitHub"

kural=(--attribute-mapping='google.subject=assertion.sub,attribute.repository_id=assertion.repository_id'
    --attribute-condition="assertion.repository_id == '$DEPO_NO' && assertion.ref == 'refs/heads/main'")
yer=(--project="$proje" --location=global --workload-identity-pool="$HAVUZ")
if g iam workload-identity-pools providers describe "$SAGLAYICI" "${yer[@]}" >/dev/null 2>&1; then
    g iam workload-identity-pools providers update-oidc "$SAGLAYICI" "${yer[@]}" "${kural[@]}"
else
    dene g iam workload-identity-pools providers create-oidc "$SAGLAYICI" "${yer[@]}" "${kural[@]}" \
        --issuer-uri=https://token.actions.githubusercontent.com
fi

numara=$(g projects describe "$proje" --format='value(projectNumber)')
havuz=projects/$numara/locations/global/workloadIdentityPools/$HAVUZ
dene g iam service-accounts add-iam-policy-binding "$eposta" --project="$proje" --format=none \
    --role=roles/iam.workloadIdentityUser \
    --member="principalSet://iam.googleapis.com/$havuz/attribute.repository_id/$DEPO_NO"

cat <<SON

Google Cloud tarafı hazır. Şimdi:

1. Play Console > Kullanıcılar ve izinler > Yeni kullanıcı davet et. E-posta olarak bunu yaz:
     $eposta
   Uygulama izinlerinde yalnızca bu uygulamayı seç. Hangi izinlerin verileceği docs/play.md içinde.

2. Şu iki satırı Claude'a gönder. Gizli değiller, $DEPO dışında bir işe yaramazlar:
     servis hesabı: $eposta
     sağlayıcı: $havuz/providers/$SAGLAYICI
SON
