#include <jni.h>
#include <vulkan/vulkan.h>
#include <sstream>
#include <vector>

extern "C" JNIEXPORT jstring JNICALL
Java_app_tew2_android_MainActivity_getVulkanReport(JNIEnv* env, jclass) {
    VkApplicationInfo app{};
    app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app.pApplicationName = "TEW2 Android Diagnostics";
    app.apiVersion = VK_API_VERSION_1_0;

    VkInstanceCreateInfo create{};
    create.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    create.pApplicationInfo = &app;

    VkInstance instance = VK_NULL_HANDLE;
    VkResult result = vkCreateInstance(&create, nullptr, &instance);
    if (result != VK_SUCCESS) {
        std::ostringstream msg;
        msg << "Vulkan nativo: fallo al crear instancia (VkResult " << result << ")";
        return env->NewStringUTF(msg.str().c_str());
    }

    uint32_t count = 0;
    result = vkEnumeratePhysicalDevices(instance, &count, nullptr);
    if (result != VK_SUCCESS || count == 0) {
        vkDestroyInstance(instance, nullptr);
        return env->NewStringUTF("Vulkan nativo: no se detectaron GPU físicas");
    }

    std::vector<VkPhysicalDevice> devices(count);
    result = vkEnumeratePhysicalDevices(instance, &count, devices.data());
    if (result != VK_SUCCESS) {
        vkDestroyInstance(instance, nullptr);
        return env->NewStringUTF("Vulkan nativo: error enumerando dispositivos");
    }

    std::ostringstream report;
    report << "Vulkan nativo: disponible; dispositivos: " << count;
    for (uint32_t i = 0; i < count; ++i) {
        VkPhysicalDeviceProperties p{};
        vkGetPhysicalDeviceProperties(devices[i], &p);
        report << "\nGPU " << (i + 1) << ": " << p.deviceName;
        report << "\nVendor ID: 0x" << std::hex << p.vendorID;
        report << "\nDevice ID: 0x" << p.deviceID << std::dec;
        report << "\nAPI Vulkan: " << VK_VERSION_MAJOR(p.apiVersion)
               << "." << VK_VERSION_MINOR(p.apiVersion)
               << "." << VK_VERSION_PATCH(p.apiVersion);
        report << "\nDriver version (código): " << p.driverVersion;
        report << "\nTipo: ";
        switch (p.deviceType) {
            case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU: report << "GPU integrada"; break;
            case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU: report << "GPU dedicada"; break;
            case VK_PHYSICAL_DEVICE_TYPE_CPU: report << "CPU/software"; break;
            case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU: report << "GPU virtual"; break;
            default: report << "Desconocido"; break;
        }
    }
    vkDestroyInstance(instance, nullptr);
    return env->NewStringUTF(report.str().c_str());
}
