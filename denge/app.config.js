/**
 * Adds Huawei Health (HMS) support only when building for Huawei devices:
 *   EXPO_PUBLIC_HUAWEI=1 npx expo prebuild
 * Requires huawei/agconnect-services.json from AppGallery Connect (see README).
 */
module.exports = ({ config }) => {
  if (process.env.EXPO_PUBLIC_HUAWEI === '1') {
    config.plugins = [...(config.plugins ?? []), './plugins/withHuaweiHealth'];
  }
  return config;
};
