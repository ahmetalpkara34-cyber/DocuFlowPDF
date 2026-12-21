/**
 * Config plugin for Huawei Health Kit (HMS) on Android.
 * - adds the Huawei Maven repository
 * - adds and applies the AppGallery Connect gradle plugin when huawei/agconnect-services.json exists
 */
const fs = require('fs');
const path = require('path');
const { withProjectBuildGradle, withAppBuildGradle, withDangerousMod } = require('expo/config-plugins');

const REPO = "maven { url 'https://developer.huawei.com/repo/' }";
const AGCP = "classpath 'com.huawei.agconnect:agcp:1.9.1.301'";

const withHuaweiHealth = (config) => {
  config = withProjectBuildGradle(config, (c) => {
    let s = c.modResults.contents;
    if (!s.includes('developer.huawei.com/repo')) {
      s = s.replace(/repositories\s*\{/g, (m) => `${m}\n        ${REPO}`);
    }
    if (!s.includes('com.huawei.agconnect:agcp')) {
      s = s.replace(/dependencies\s*\{/, (m) => `${m}\n        ${AGCP}`);
    }
    c.modResults.contents = s;
    return c;
  });
  config = withDangerousMod(config, [
    'android',
    async (c) => {
      const src = path.join(c.modRequest.projectRoot, 'huawei', 'agconnect-services.json');
      if (fs.existsSync(src)) fs.copyFileSync(src, path.join(c.modRequest.platformProjectRoot, 'app', 'agconnect-services.json'));
      return c;
    },
  ]);
  config = withAppBuildGradle(config, (c) => {
    const has = fs.existsSync(path.join(c.modRequest.projectRoot, 'huawei', 'agconnect-services.json'));
    if (has && !c.modResults.contents.includes('com.huawei.agconnect')) {
      c.modResults.contents += "\napply plugin: 'com.huawei.agconnect'\n";
    }
    return c;
  });
  return config;
};

module.exports = withHuaweiHealth;
