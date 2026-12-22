let loading;

export function loadKakaoSdk(key) {
  if (window.kakao?.maps?.Map && window.kakao.maps.services?.Places) {
    return Promise.resolve(window.kakao);
  }
  if (loading) return loading;

  // Share the in-flight request across routes, including the place search library.
  const script = document.createElement("script");
  loading = new Promise((resolve, reject) => {
    const fail = () => {
      clearTimeout(timer);
      reject(new Error("Kakao Maps and place search could not load"));
    };
    const timer = setTimeout(fail, 15000);
    script.src = "https://dapi.kakao.com/v2/maps/sdk.js?" +
      new URLSearchParams({ appkey: key, autoload: "false", libraries: "services" });
    script.onerror = fail;
    script.onload = () => {
      const maps = window.kakao?.maps;
      if (!maps?.load) return fail();
      maps.load(() => {
        if (!maps.Map || !maps.services?.Places) return fail();
        clearTimeout(timer);
        resolve(window.kakao);
      });
    };
    document.head.appendChild(script);
  }).catch(error => {
    script.remove();
    loading = undefined;
    throw error;
  });
  return loading;
}
