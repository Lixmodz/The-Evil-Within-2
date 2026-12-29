#include <jni.h>
#include <vulkan/vulkan.h>
#include <sstream>
#include <vector>
#include <cstring>

static bool hasDeviceExtension(VkPhysicalDevice device, const char* name) {
    uint32_t count = 0;
    if (vkEnumerateDeviceExtensionProperties(device, nullptr, &count, nullptr) != VK_SUCCESS) return false;
    std::vector<VkExtensionProperties> extensions(count);
    if (vkEnumerateDeviceExtensionProperties(device, nullptr, &count, extensions.data()) != VK_SUCCESS) return false;
    for (const auto& extension : extensions) {
        if (std::strcmp(extension.extensionName, name) == 0) return true;
    }
    return false;
}

extern "C" JNIEXPORT jstring JNICALL
Java_app_tew2_android_MainActivity_getVulkanReport(JNIEnv* env, jclass) {
    VkApplicationInfo app{};
    app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app.pApplicationName = "TEW2 Android Diagnostics";
    app.apiVersion = VK_API_VERSION_1_1;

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

    // Vulkan 1.1+ commands are loaded through the instance proc-address function.
    auto getProperties2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
        vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceProperties2"));
    if (!getProperties2) {
        getProperties2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
            vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceProperties2KHR"));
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
        VkPhysicalDeviceProperties basic{};
        vkGetPhysicalDeviceProperties(devices[i], &basic);

        const bool coreDriverProperties =
            VK_VERSION_MAJOR(basic.apiVersion) > 1 ||
            (VK_VERSION_MAJOR(basic.apiVersion) == 1 && VK_VERSION_MINOR(basic.apiVersion) >= 2);
        const bool extensionDriverProperties =
            hasDeviceExtension(devices[i], VK_KHR_DRIVER_PROPERTIES_EXTENSION_NAME);
        const bool supportsDriverProperties =
            coreDriverProperties || extensionDriverProperties;

        VkPhysicalDeviceProperties properties = basic;
        VkPhysicalDeviceDriverProperties driver{};
        driver.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES;

        if (getProperties2) {
            VkPhysicalDeviceProperties2 properties2{};
            properties2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
            if (supportsDriverProperties) properties2.pNext = &driver;
            getProperties2(devices[i], &properties2);
            properties = properties2.properties;
        }

        report << "\\nGPU " << (i + 1) << ": " << properties.deviceName;
        report << "\\nVendor ID: 0x" << std::hex << properties.vendorID;
        report << "\\nDevice ID: 0x" << properties.deviceID << std::dec;
        report << "\\nAPI Vulkan: " << VK_VERSION_MAJOR(properties.apiVersion)
               << "." << VK_VERSION_MINOR(properties.apiVersion)
               << "." << VK_VERSION_PATCH(properties.apiVersion);
        report << "\\nDriver version (código): " << properties.driverVersion;
        if (supportsDriverProperties && getProperties2) {
            report << "\\nControlador: " << driver.driverName;
            report << "\\nInformación del controlador: " << driver.driverInfo;
            report << "\\nDriver ID: " << static_cast<int>(driver.driverID);
        } else if (!getProperties2) {
            report << "\\nControlador: consulta avanzada no disponible";
        } else {
            report << "\\nControlador: propiedades detalladas no anunciadas";
        }
        report << "\\nTipo: ";
        switch (properties.deviceType) {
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
