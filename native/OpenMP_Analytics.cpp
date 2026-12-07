#include <omp.h>

#include <fstream>
#include <iomanip>
#include <iostream>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>

namespace {

bool parse_price(const std::string& line, double& price) {
    const std::size_t first_comma = line.find(',');
    if (first_comma == std::string::npos) {
        return false;
    }
    const std::size_t second_comma = line.find(',', first_comma + 1);
    if (second_comma == std::string::npos) {
        return false;
    }

    try {
        price = std::stod(line.substr(first_comma + 1, second_comma - first_comma - 1));
        return price > 0.0;
    } catch (const std::invalid_argument&) {
        return false;
    } catch (const std::out_of_range&) {
        return false;
    }
}

}  // namespace

int main(int argc, char* argv[]) {
    const std::string csv_path = argc > 1 ? argv[1] : "target/live-prices.csv";
    std::ifstream input(csv_path);
    if (!input) {
        std::cerr << "Cannot open " << csv_path
                  << ". Start the Java Shared Memory App first to export live prices.\n";
        return 2;
    }

    std::vector<double> prices;
    std::string line;
    std::getline(input, line);  // CSV header
    while (std::getline(input, line)) {
        double price = 0.0;
        if (parse_price(line, price)) {
            prices.push_back(price);
        } else {
            std::cerr << "Skipping malformed price row: " << line << '\n';
        }
    }

    if (prices.empty()) {
        std::cerr << "The CSV contains no valid prices: " << csv_path << '\n';
        return 2;
    }

    double total = 0.0;
    for (double price : prices) {
        total += price;
    }
    const double mean = total / static_cast<double>(prices.size());
    std::vector<double> deviations(prices.size());
    double total_deviation = 0.0;

    std::cout << "OpenMP parallel region: " << omp_get_max_threads() << " maximum threads\n";
#pragma omp parallel
    {
#pragma omp critical
        {
            std::cout << "OpenMP thread [" << omp_get_thread_num()
                      << " of " << omp_get_num_threads() << "] ready\n";
        }
    }

#pragma omp parallel for schedule(static) reduction(+ : total_deviation)
    for (int index = 0; index < static_cast<int>(prices.size()); ++index) {
        const double percent_from_mean = ((prices[index] - mean) / mean) * 100.0;
        deviations[static_cast<std::size_t>(index)] = percent_from_mean;
        total_deviation += percent_from_mean;
    }

    std::cout << std::fixed << std::setprecision(4)
              << "Processed " << prices.size() << " live price rows in parallel.\n"
              << "Mean price: " << mean << '\n'
              << "Mean deviation from mean (%): "
              << total_deviation / static_cast<double>(deviations.size()) << '\n'
              << "Price deviations (%):";
    for (double deviation : deviations) {
        std::cout << ' ' << deviation;
    }
    std::cout << '\n';
    return 0;
}
