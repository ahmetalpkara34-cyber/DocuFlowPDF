// Huawei HMS Health is linked only for Huawei builds (EXPO_PUBLIC_HUAWEI=1); other builds stay free of HMS code.
module.exports = {
  dependencies:
    process.env.EXPO_PUBLIC_HUAWEI === '1'
      ? {}
      : {
          '@hmscore/react-native-hms-health': { platforms: { android: null, ios: null } },
        },
};
